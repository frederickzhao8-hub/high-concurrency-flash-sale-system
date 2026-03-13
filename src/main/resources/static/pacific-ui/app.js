const API_BASE = window.location.origin;
const TOKEN_KEY = "pacific_demo_token";

const state = {
    token: localStorage.getItem(TOKEN_KEY) || "",
    user: null,
    types: [],
    shops: [],
    selectedTypeId: null,
    selectedShop: null,
    vouchers: [],
    logs: [],
    orderedVoucherIds: new Set(),
    pendingVoucherId: null
};

const elements = {
    baseUrlValue: document.getElementById("baseUrlValue"),
    serverStatus: document.getElementById("serverStatus"),
    messageBar: document.getElementById("messageBar"),
    requestLog: document.getElementById("requestLog"),
    phoneInput: document.getElementById("phoneInput"),
    codeInput: document.getElementById("codeInput"),
    tokenInput: document.getElementById("tokenInput"),
    userCard: document.getElementById("userCard"),
    typeTabs: document.getElementById("typeTabs"),
    shopGrid: document.getElementById("shopGrid"),
    shopDetail: document.getElementById("shopDetail"),
    voucherList: document.getElementById("voucherList"),
    seckillFeedback: document.getElementById("seckillFeedback"),
    shopSearchInput: document.getElementById("shopSearchInput"),
    sendCodeBtn: document.getElementById("sendCodeBtn"),
    loginBtn: document.getElementById("loginBtn"),
    saveTokenBtn: document.getElementById("saveTokenBtn"),
    logoutBtn: document.getElementById("logoutBtn"),
    refreshUserBtn: document.getElementById("refreshUserBtn"),
    searchBtn: document.getElementById("searchBtn"),
    resetBtn: document.getElementById("resetBtn"),
    clearLogBtn: document.getElementById("clearLogBtn")
};

function setMessage(message, type = "info") {
    elements.messageBar.textContent = message;
    const palette = {
        info: ["rgba(216, 166, 67, 0.16)", "#705017"],
        success: ["rgba(31, 122, 90, 0.16)", "#1f6349"],
        error: ["rgba(191, 91, 44, 0.16)", "#8a3f1c"]
    };
    const [background, color] = palette[type] || palette.info;
    elements.messageBar.style.background = background;
    elements.messageBar.style.color = color;
}

function logRequest(title, payload) {
    state.logs.unshift({
        title,
        payload: typeof payload === "string" ? payload : JSON.stringify(payload, null, 2)
    });
    state.logs = state.logs.slice(0, 12);
    renderLogs();
}

function renderLogs() {
    if (!state.logs.length) {
        elements.requestLog.innerHTML = '<div class="empty-card">暂无请求记录。</div>';
        return;
    }
    elements.requestLog.innerHTML = state.logs.map((item) => `
        <div class="log-entry">
            <strong>${escapeHtml(item.title)}</strong>
            <div>${escapeHtml(item.payload)}</div>
        </div>
    `).join("");
}

function escapeHtml(value) {
    return String(value ?? "")
        .replaceAll("&", "&amp;")
        .replaceAll("<", "&lt;")
        .replaceAll(">", "&gt;")
        .replaceAll('"', "&quot;");
}

async function apiRequest(path, options = {}) {
    const headers = {
        ...(options.body ? { "Content-Type": "application/json" } : {})
    };
    if (state.token) {
        headers.authorization = state.token;
    }

    const response = await fetch(`${API_BASE}${path}`, {
        method: options.method || "GET",
        headers,
        body: options.body ? JSON.stringify(options.body) : undefined
    });

    const text = await response.text();
    let payload;
    try {
        payload = text ? JSON.parse(text) : null;
    } catch (error) {
        payload = text;
    }

    logRequest(`${options.method || "GET"} ${path}`, payload ?? `HTTP ${response.status}`);

    if (!response.ok) {
        const message = payload?.errorMsg || `HTTP ${response.status}`;
        throw new Error(message);
    }
    if (payload && payload.success === false) {
        throw new Error(payload.errorMsg || "Request failed");
    }
    return payload;
}

function persistToken() {
    elements.tokenInput.value = state.token;
    if (state.token) {
        localStorage.setItem(TOKEN_KEY, state.token);
    } else {
        localStorage.removeItem(TOKEN_KEY);
    }
}

function renderUser() {
    if (!state.user) {
        elements.userCard.className = "user-card empty";
        elements.userCard.innerHTML = `
            <span class="user-badge">未登录</span>
            <div>
                <strong>当前没有有效登录态</strong>
                <p>公共接口可以直接浏览；需要下单时再带 token 即可。</p>
            </div>
        `;
        return;
    }
    elements.userCard.className = "user-card";
    elements.userCard.innerHTML = `
        <span class="user-badge">在线</span>
        <div>
            <strong>${escapeHtml(state.user.nickName || "Pacific User")}</strong>
            <p>User ID: ${escapeHtml(state.user.id)}${state.user.icon ? ` | Avatar: ${escapeHtml(state.user.icon)}` : ""}</p>
        </div>
    `;
}

function money(value) {
    if (value === null || value === undefined) {
        return "--";
    }
    return `¥${(Number(value) / 100).toFixed(2)}`;
}

function score(value) {
    if (value === null || value === undefined) {
        return "--";
    }
    return (Number(value) / 10).toFixed(1);
}

function getPrimaryImage(images) {
    const first = (images || "").split(",").map((item) => item.trim()).find(Boolean);
    return first || "";
}

function isSeckillVoucher(voucher) {
    return voucher.type === 1 || voucher.stock !== null || voucher.beginTime || voucher.endTime;
}

function renderTypeTabs() {
    if (!state.types.length) {
        elements.typeTabs.innerHTML = '<div class="empty-card">暂无分类数据。</div>';
        return;
    }
    elements.typeTabs.innerHTML = state.types.map((type) => `
        <button class="type-tab ${type.id === state.selectedTypeId ? "active" : ""}" data-type-id="${type.id}" type="button">
            ${escapeHtml(type.name)}
        </button>
    `).join("");
}

function renderShops() {
    if (!state.shops.length) {
        elements.shopGrid.innerHTML = '<div class="empty-card">当前条件下没有找到店铺。</div>';
        return;
    }

    elements.shopGrid.innerHTML = state.shops.map((shop) => {
        const image = getPrimaryImage(shop.images);
        const isActive = Number(state.selectedShop?.id) === Number(shop.id);
        return `
            <article class="shop-card ${isActive ? "active" : ""}">
                ${image ? `<img src="${escapeHtml(image)}" alt="${escapeHtml(shop.name)}">` : '<div class="empty-card">No image</div>'}
                <div class="shop-title-row">
                    <h3>${escapeHtml(shop.name)}</h3>
                    <span class="chip highlight">${money(shop.avgPrice)} / 人</span>
                </div>
                <div class="shop-chip-row">
                    <span class="chip success">评分 ${score(shop.score)}</span>
                    <span class="chip">销量 ${escapeHtml(shop.sold ?? 0)}</span>
                    <span class="chip">评论 ${escapeHtml(shop.comments ?? 0)}</span>
                    ${shop.distance ? `<span class="chip">距离 ${escapeHtml(Number(shop.distance).toFixed(0))} m</span>` : ""}
                </div>
                <div class="shop-meta">
                    <span>商圈：${escapeHtml(shop.area || "--")}</span>
                    <span>营业时间：${escapeHtml(shop.openHours || "--")}</span>
                    <span>地址：${escapeHtml(shop.address || "--")}</span>
                </div>
                <div class="shop-actions">
                    <span class="chip">${isActive ? "当前已选中" : `分类 ${escapeHtml(shop.typeId)}`}</span>
                    <button class="primary-btn" type="button" data-shop-id="${shop.id}">${isActive ? "查看已选详情" : "查看详情"}</button>
                </div>
            </article>
        `;
    }).join("");
}

function scrollToDetailPanel() {
    requestAnimationFrame(() => {
        elements.shopDetail.scrollIntoView({
            behavior: "smooth",
            block: "start"
        });
    });
}

function renderSelectedShop() {
    if (!state.selectedShop) {
        elements.shopDetail.className = "shop-detail empty-state";
        elements.shopDetail.innerHTML = `
            <h3>选择一个店铺</h3>
            <p>左侧点开任意店铺后，这里会展示详情、券信息和秒杀入口。</p>
        `;
        return;
    }

    const shop = state.selectedShop;
    elements.shopDetail.className = "shop-detail";
    elements.shopDetail.innerHTML = `
        <div class="shop-title-row">
            <h3>${escapeHtml(shop.name)}</h3>
            <span class="chip highlight">${money(shop.avgPrice)} / 人</span>
        </div>
        <div class="shop-chip-row">
            <span class="chip success">评分 ${score(shop.score)}</span>
            <span class="chip">销量 ${escapeHtml(shop.sold ?? 0)}</span>
            <span class="chip">评论 ${escapeHtml(shop.comments ?? 0)}</span>
        </div>
        <div class="detail-list">
            <span>商圈：${escapeHtml(shop.area || "--")}</span>
            <span>营业时间：${escapeHtml(shop.openHours || "--")}</span>
            <span>地址：${escapeHtml(shop.address || "--")}</span>
            <span>经纬度：${escapeHtml(shop.x ?? "--")}, ${escapeHtml(shop.y ?? "--")}</span>
        </div>
    `;
}

function renderSeckillFeedback({ type = "", title = "", detail = "" } = {}) {
    const className = type ? `seckill-feedback ${type}` : "seckill-feedback empty-card";
    elements.seckillFeedback.className = className;
    if (!title) {
        elements.seckillFeedback.innerHTML = "这里会展示秒杀结果、订单号和库存变化。";
        return;
    }
    elements.seckillFeedback.innerHTML = `
        <strong>${escapeHtml(title)}</strong>
        <div>${escapeHtml(detail)}</div>
    `;
}

function renderVouchers() {
    if (!state.selectedShop) {
        elements.voucherList.innerHTML = "";
        renderSeckillFeedback();
        return;
    }
    if (!state.vouchers.length) {
        elements.voucherList.innerHTML = `
            <div class="empty-card">
                当前店铺没有可用优惠券。若要演示秒杀，可先通过接口创建一张秒杀券。
            </div>
        `;
        renderSeckillFeedback();
        return;
    }

    elements.voucherList.innerHTML = state.vouchers.map((voucher) => {
        const seckill = isSeckillVoucher(voucher);
        const statusLabel = seckill ? "秒杀券" : "普通券";
        const isPending = Number(state.pendingVoucherId) === Number(voucher.id);
        const isOrdered = state.orderedVoucherIds.has(Number(voucher.id));
        const buttonClass = isOrdered ? "primary-btn repeat-btn" : "primary-btn";
        const buttonText = isPending ? "秒杀中..." : isOrdered ? "再次提交验证一人一单" : "立即秒杀";
        return `
            <article class="voucher-card">
                <div class="voucher-chip-row">
                    <span class="chip ${seckill ? "highlight" : ""}">${statusLabel}</span>
                    ${voucher.stock !== null && voucher.stock !== undefined ? `<span class="chip success">库存 ${escapeHtml(voucher.stock)}</span>` : ""}
                    ${voucher.beginTime ? `<span class="chip">开始 ${escapeHtml(voucher.beginTime.replace("T", " "))}</span>` : ""}
                    ${voucher.endTime ? `<span class="chip">结束 ${escapeHtml(voucher.endTime.replace("T", " "))}</span>` : ""}
                </div>
                <h4>${escapeHtml(voucher.title)}</h4>
                <div class="voucher-meta">
                    <span>${escapeHtml(voucher.subTitle || "暂无副标题")}</span>
                </div>
                <div class="voucher-price-row">
                    <span class="voucher-actual">${money(voucher.actualValue)}</span>
                    <span class="voucher-pay">支付 ${money(voucher.payValue)}</span>
                </div>
                <div class="voucher-rules">${escapeHtml((voucher.rules || "暂无规则").replaceAll("\\n", "\n"))}</div>
                <div class="voucher-actions">
                    <span class="chip">Voucher ID ${escapeHtml(voucher.id)}</span>
                    ${seckill
                        ? `<button class="${buttonClass} ${isPending ? "is-loading" : ""}" type="button" data-voucher-id="${voucher.id}" ${isPending ? "disabled" : ""}>${buttonText}</button>`
                        : `<button class="ghost-btn" type="button" disabled>普通券不走秒杀链路</button>`}
                </div>
            </article>
        `;
    }).join("");
}

async function fetchCurrentUser({ silent = false } = {}) {
    if (!state.token) {
        state.user = null;
        renderUser();
        if (!silent) {
            setMessage("当前没有 token，公共接口可直接浏览。", "info");
        }
        return;
    }

    try {
        const payload = await apiRequest("/user/me");
        state.user = payload.data || null;
        renderUser();
        if (!silent) {
            setMessage("登录态有效，当前用户信息已刷新。", "success");
        }
    } catch (error) {
        state.user = null;
        renderUser();
        setMessage(`Token 校验失败：${error.message}`, "error");
    }
}

async function loadTypes() {
    const payload = await apiRequest("/shop-type/list");
    state.types = payload.data || [];
    if (!state.selectedTypeId && state.types.length) {
        state.selectedTypeId = state.types[0].id;
    }
    renderTypeTabs();
}

async function loadShopsByType(typeId) {
    const payload = await apiRequest(`/shop/of/type?typeId=${encodeURIComponent(typeId)}&current=1`);
    state.shops = payload.data || [];
    renderShops();
    if (state.shops.length) {
        await selectShop(state.shops[0].id, { silent: true });
    } else {
        state.selectedShop = null;
        state.vouchers = [];
        renderSelectedShop();
        renderVouchers();
    }
}

async function searchShopsByName(name) {
    const payload = await apiRequest(`/shop/of/name?name=${encodeURIComponent(name)}&current=1`);
    state.shops = payload.data || [];
    renderShops();
    if (state.shops.length) {
        await selectShop(state.shops[0].id, { silent: true });
        setMessage(`已找到 ${state.shops.length} 家店铺。`, "success");
    } else {
        state.selectedShop = null;
        state.vouchers = [];
        renderSelectedShop();
        renderVouchers();
        setMessage("没有找到匹配的店铺。", "info");
    }
}

async function selectShop(shopId, { silent = false } = {}) {
    try {
        if (!silent) {
            setMessage("正在加载店铺详情和优惠券。", "info");
        }
        const shopPayload = await apiRequest(`/shop/${shopId}`);
        const voucherPayload = await apiRequest(`/voucher/list/${shopId}`);
        state.selectedShop = shopPayload.data || null;
        state.vouchers = voucherPayload.data || [];
        state.pendingVoucherId = null;
        renderShops();
        renderSelectedShop();
        renderSeckillFeedback();
        renderVouchers();
        if (!silent && state.selectedShop) {
            setMessage(`已切换到 ${state.selectedShop.name}。`, "success");
            scrollToDetailPanel();
        }
    } catch (error) {
        setMessage(`加载店铺详情失败：${error.message}`, "error");
    }
}

async function sendCode() {
    const phone = elements.phoneInput.value.trim();
    if (!phone) {
        setMessage("先输入手机号。", "error");
        return;
    }
    try {
        await apiRequest(`/user/code?phone=${encodeURIComponent(phone)}`, { method: "POST" });
        setMessage("验证码已发送。开发环境请到 Redis 读取对应 key。", "success");
    } catch (error) {
        setMessage(`发送验证码失败：${error.message}`, "error");
    }
}

async function login() {
    const phone = elements.phoneInput.value.trim();
    const code = elements.codeInput.value.trim();
    if (!phone || !code) {
        setMessage("手机号和验证码都要填写。", "error");
        return;
    }
    try {
        const payload = await apiRequest("/user/login", {
            method: "POST",
            body: { phone, code }
        });
        state.token = payload.data || "";
        state.orderedVoucherIds.clear();
        state.pendingVoucherId = null;
        persistToken();
        await fetchCurrentUser({ silent: true });
        setMessage("登录成功，token 已保存到浏览器本地。", "success");
    } catch (error) {
        setMessage(`登录失败：${error.message}`, "error");
    }
}

function saveToken() {
    state.token = elements.tokenInput.value.trim();
    state.orderedVoucherIds.clear();
    state.pendingVoucherId = null;
    persistToken();
    renderVouchers();
    fetchCurrentUser();
}

async function performLogout() {
    if (!state.token) {
        return "";
    }
    const previousToken = state.token;
    try {
        await apiRequest("/user/logout", { method: "POST" });
    } catch (error) {
        logRequest("POST /user/logout", `logout ignored: ${error.message}`);
    } finally {
        state.token = "";
        state.user = null;
        state.orderedVoucherIds.clear();
        state.pendingVoucherId = null;
        persistToken();
        renderUser();
        renderVouchers();
    }
    return previousToken;
}

async function logout() {
    if (!state.token) {
        setMessage("当前没有 token。", "info");
        return;
    }
    await performLogout();
    renderSeckillFeedback({
        title: "当前登录态已清除",
        detail: "如果你要继续演示秒杀，请重新粘贴 token 或重新登录。"
    });
    setMessage("已退出登录，本地 token 已清除。", "success");
}

async function seckillVoucher(voucherId) {
    if (!state.token) {
        setMessage("先登录或粘贴 token，再发起秒杀。", "error");
        return;
    }
    state.pendingVoucherId = Number(voucherId);
    renderVouchers();
    renderSeckillFeedback({
        title: "正在提交秒杀请求",
        detail: `Voucher ID ${voucherId} 正在进入异步下单链路。`
    });
    try {
        const payload = await apiRequest(`/voucher-order/seckill/${voucherId}`, { method: "POST" });
        const orderId = payload.data;
        state.orderedVoucherIds.add(Number(voucherId));
        const currentVoucher = state.vouchers.find((item) => Number(item.id) === Number(voucherId));
        if (currentVoucher && currentVoucher.stock !== null && currentVoucher.stock !== undefined) {
            currentVoucher.stock = Math.max(0, Number(currentVoucher.stock) - 1);
        }
        state.pendingVoucherId = null;
        renderVouchers();
        renderSeckillFeedback({
            type: "success",
            title: "秒杀成功",
            detail: orderId
                ? `订单号 ${orderId} 已创建，页面库存已同步减 1。`
                : "秒杀请求已提交。"
        });
        setMessage(orderId ? `秒杀请求成功，订单号 ${orderId}。` : "秒杀请求已提交。", "success");
    } catch (error) {
        state.pendingVoucherId = null;
        renderVouchers();
        renderSeckillFeedback({
            type: "error",
            title: "秒杀失败",
            detail: error.message
        });
        setMessage(`秒杀失败：${error.message}`, "error");
    }
}

async function checkBackend() {
    elements.baseUrlValue.textContent = API_BASE;
    try {
        await apiRequest("/shop/1");
        elements.serverStatus.textContent = "Backend Online";
        setMessage("后端可用，正在加载分类和店铺数据。", "success");
    } catch (error) {
        elements.serverStatus.textContent = "Backend Unreachable";
        setMessage(`后端不可用：${error.message}`, "error");
        throw error;
    }
}

function bindEvents() {
    elements.sendCodeBtn.addEventListener("click", sendCode);
    elements.loginBtn.addEventListener("click", login);
    elements.saveTokenBtn.addEventListener("click", saveToken);
    elements.logoutBtn.addEventListener("click", logout);
    elements.refreshUserBtn.addEventListener("click", () => fetchCurrentUser());
    elements.searchBtn.addEventListener("click", () => searchShopsByName(elements.shopSearchInput.value.trim()));
    elements.resetBtn.addEventListener("click", async () => {
        elements.shopSearchInput.value = "";
        renderTypeTabs();
        if (state.selectedTypeId) {
            await loadShopsByType(state.selectedTypeId);
            setMessage("已恢复分类浏览。", "success");
        }
    });
    elements.clearLogBtn.addEventListener("click", () => {
        state.logs = [];
        renderLogs();
        setMessage("请求记录已清空。", "info");
    });

    elements.typeTabs.addEventListener("click", async (event) => {
        const button = event.target.closest("[data-type-id]");
        if (!button) {
            return;
        }
        state.selectedTypeId = Number(button.dataset.typeId);
        renderTypeTabs();
        await loadShopsByType(state.selectedTypeId);
    });

    elements.shopGrid.addEventListener("click", async (event) => {
        const button = event.target.closest("[data-shop-id]");
        if (!button) {
            return;
        }
        await selectShop(button.dataset.shopId);
    });

    elements.voucherList.addEventListener("click", async (event) => {
        const button = event.target.closest("[data-voucher-id]");
        if (!button) {
            return;
        }
        await seckillVoucher(button.dataset.voucherId);
    });
}

async function init() {
    elements.tokenInput.value = state.token;
    renderLogs();
    renderUser();
    bindEvents();

    try {
        await checkBackend();
        await loadTypes();
        await loadShopsByType(state.selectedTypeId);
        await fetchCurrentUser({ silent: true });
    } catch (error) {
        logRequest("Initialization", error.message);
    }
}

init();
