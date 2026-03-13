package com.pacific.utils;

import java.io.File;

public class SystemConstants {
    public static final String IMAGE_UPLOAD_DIR = System.getProperty(
            "pacific.image-upload-dir",
            System.getProperty("user.dir")
                    + File.separator
                    + "data"
                    + File.separator
                    + "nginx"
                    + File.separator
                    + "html"
                    + File.separator
                    + "pacific"
                    + File.separator
                    + "imgs"
    );
    public static final String USER_NICK_NAME_PREFIX = "user_";
    public static final int DEFAULT_PAGE_SIZE = 5;
    public static final int MAX_PAGE_SIZE = 10;
}
