package com.aliyun.autowonder.notification;

/** 通知正文截断：省略号计入总上限，且不切开 UTF-16 代理对。 */
final class NotificationText {

    static final int MAX_LENGTH = 200;

    private NotificationText() {
    }

    static String truncate(String value) {
        String text = value == null ? "" : value;
        if (text.length() <= MAX_LENGTH) {
            return text;
        }
        int end = MAX_LENGTH - 1;
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "…";
    }
}
