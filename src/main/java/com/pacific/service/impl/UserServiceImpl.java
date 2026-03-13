package com.pacific.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.bean.copier.CopyOptions;
import cn.hutool.core.lang.UUID;
import cn.hutool.core.util.StrUtil;
import cn.hutool.core.util.RandomUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.pacific.dto.LoginFormDTO;
import com.pacific.dto.Result;
import com.pacific.dto.UserDTO;
import com.pacific.entity.User;
import com.pacific.mapper.UserMapper;
import com.pacific.service.IUserService;
import com.pacific.utils.RedisConstants;
import com.pacific.utils.RegexUtils;
import com.pacific.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import javax.servlet.http.HttpSession;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static com.pacific.utils.RedisConstants.*;
import static com.pacific.utils.SystemConstants.*;


/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
@Slf4j
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements IUserService {
    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Override
    public Result sendCode(String phone, HttpSession session) {
        //校验手机号
        if (RegexUtils.isPhoneInvalid(phone)) {
            //手机号不符合
            return Result.fail("手机号格式错误");
        }
        if (isPhoneBlacklisted(phone)) {
            return Result.fail("当前手机号已被限制，请稍后再试");
        }
        Boolean allowSend = stringRedisTemplate.opsForValue()
                .setIfAbsent(LOGIN_CODE_COOLDOWN_KEY + phone, "1", LOGIN_CODE_COOLDOWN_TTL, TimeUnit.SECONDS);
        if (Boolean.FALSE.equals(allowSend)) {
            return Result.fail("验证码发送过于频繁，请稍后再试");
        }
        String date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        Long sendCount = stringRedisTemplate.opsForValue().increment(LOGIN_CODE_SEND_COUNT_KEY + phone + ":" + date);
        if (sendCount != null && sendCount == 1L) {
            stringRedisTemplate.expire(LOGIN_CODE_SEND_COUNT_KEY + phone + ":" + date, LOGIN_CODE_SEND_COUNT_TTL, TimeUnit.DAYS);
        }
        if (sendCount != null && sendCount > LOGIN_CODE_SEND_DAILY_LIMIT) {
            addPhoneToBlacklist(phone, "验证码发送超限");
            return Result.fail("验证码发送次数超限，请明天再试");
        }
        //手机号符合,生成验证码
        String code = RandomUtil.randomNumbers(6);
        /*//保存验证码到session
        session.setAttribute("code", code);*/
        //保存验证码到redis
        stringRedisTemplate.opsForValue().set(LOGIN_CODE_KEY + phone, code, LOGIN_CODE_TTL, TimeUnit.MINUTES);
        //发送验证码
        log.debug("发送验证码成功，验证码：{}", code);
        //返回ok
        return Result.ok();
    }

    @Override
    public Result login(LoginFormDTO loginForm, HttpSession session) {
        //校验手机号
        String phone = loginForm.getPhone();
        if (RegexUtils.isPhoneInvalid(phone)) {
            //手机号不符合
            return Result.fail("手机号格式错误");
        }
        if (isPhoneBlacklisted(phone)) {
            return Result.fail("当前手机号已被限制登录，请稍后再试");
        }
        //从redis中获取验证码 校验验证码
        /*  Object cacheCode = session.getAttribute("code");*/
        String cacheCode = stringRedisTemplate.opsForValue().getAndDelete(LOGIN_CODE_KEY + phone);
        String code = loginForm.getCode();
        if (cacheCode == null || !cacheCode.equals(code)) {
            //不一致 报错
            recordLoginFailure(phone);
            return Result.fail("验证码错误");
        }
        clearLoginFailures(phone);
        //一致 根据手机号查询用户
        User user = baseMapper
                .selectOne(new LambdaQueryWrapper<User>()
                        .eq(User::getPhone, phone));
        //判断用户是否存在
        if (user == null) {
            //不存在 创建新用户
            user = createUserWithPhone(phone);
        }
        /*//保存用户信息到session
        session.setAttribute("user", BeanUtil.copyProperties(user, UserDTO.class));*/
        //生成token
        String token = UUID.randomUUID().toString(true);
        //userDTO转map
        UserDTO userDTO = BeanUtil.copyProperties(user, UserDTO.class);
        Map<String, Object> map = BeanUtil.beanToMap(userDTO, new HashMap<>()
                , CopyOptions.create().setIgnoreNullValue(true)
                        .setFieldValueEditor(
                                (name, value) -> value.toString()
                        ));
        //保存用户信息到redis
        stringRedisTemplate.opsForHash().putAll(LOGIN_USER_KEY + token, map);
        //设置过期时间
        stringRedisTemplate.expire(LOGIN_USER_KEY + token, LOGIN_USER_TTL, TimeUnit.MINUTES);
        return Result.ok(token);
    }

    @Override
    public Result logout(String token) {
        if (StrUtil.isBlank(token)) {
            return Result.ok();
        }
        String tokenKey = LOGIN_USER_KEY + token;
        Long ttl = stringRedisTemplate.getExpire(tokenKey, TimeUnit.MINUTES);
        if (ttl != null && ttl > 0) {
            stringRedisTemplate.opsForValue().set(LOGIN_TOKEN_BLACKLIST_KEY + token, "1", ttl, TimeUnit.MINUTES);
        }
        stringRedisTemplate.delete(tokenKey);
        return Result.ok();
    }

    @Override
    public Result sign() {
        //获取当前登陆用户
        Long id = UserHolder.getUser().getId();
        //获取日期
        LocalDateTime now = LocalDateTime.now();
        //拼接key
        String yyyyMM = now.format(DateTimeFormatter.ofPattern("yyyy:MM:"));
        String key = USER_SIGN_KEY +yyyyMM+ id;
        //获取今天是本月的第几天
        int dayOfMonth = now.getDayOfMonth();
        //写了redis
        stringRedisTemplate.opsForValue().setBit(key,dayOfMonth-1,true);
        return Result.ok();
    }

    @Override
    public Result signCount() {
        //获取当前登陆用户
        Long id = UserHolder.getUser().getId();
        //获取日期
        LocalDateTime now = LocalDateTime.now();
        //拼接key
        String yyyyMM = now.format(DateTimeFormatter.ofPattern("yyyy:MM:"));
        String key = USER_SIGN_KEY +yyyyMM+ id;
        //获取今天是本月的第几天
        int dayOfMonth = now.getDayOfMonth();
        //获取截至本月今天的所有签到记录
        List<Long> result = stringRedisTemplate.opsForValue().bitField(key
                , BitFieldSubCommands
                        .create()
                        .get(BitFieldSubCommands.BitFieldType
                                .unsigned(dayOfMonth))
                        .valueAt(0)
        );
        if (result==null||result.isEmpty()){
            return Result.ok(0);
        }
        Long num = result.get(0);
        if (num==null||num==0){
            return Result.ok(0);
        }
        //转二进制字符串
        String binaryString = Long.toBinaryString(num);
        //计算连续签到天数
        int count=0;
        for (int i = binaryString.length()-1; i >=0; i--) {
            if (binaryString.charAt(i)=='1'){
                count++;
            }
            else {
                break;
            }
        }
        //返回
        return Result.ok(count);
    }

    private User createUserWithPhone(String phone) {
        User user = new User();
        user.setPhone(phone);
        //生成随机昵称
        user.setNickName(USER_NICK_NAME_PREFIX + RandomUtil.randomString(10));
        baseMapper.insert(user);
        return user;
    }

    private boolean isPhoneBlacklisted(String phone) {
        return Boolean.TRUE.equals(stringRedisTemplate.hasKey(LOGIN_PHONE_BLACKLIST_KEY + phone));
    }

    private void recordLoginFailure(String phone) {
        Long failCount = stringRedisTemplate.opsForValue().increment(LOGIN_FAIL_COUNT_KEY + phone);
        if (failCount != null && failCount == 1L) {
            stringRedisTemplate.expire(LOGIN_FAIL_COUNT_KEY + phone, LOGIN_FAIL_COUNT_TTL, TimeUnit.MINUTES);
        }
        if (failCount != null && failCount >= LOGIN_FAIL_MAX_TIMES) {
            addPhoneToBlacklist(phone, "验证码校验失败次数过多");
            stringRedisTemplate.delete(LOGIN_FAIL_COUNT_KEY + phone);
        }
    }

    private void clearLoginFailures(String phone) {
        stringRedisTemplate.delete(LOGIN_FAIL_COUNT_KEY + phone);
    }

    private void addPhoneToBlacklist(String phone, String reason) {
        stringRedisTemplate.opsForValue().set(
                LOGIN_PHONE_BLACKLIST_KEY + phone,
                reason,
                LOGIN_BLACKLIST_TTL,
                TimeUnit.MINUTES
        );
        log.warn("phone {} added to login blacklist, reason={}", phone, reason);
    }
}
