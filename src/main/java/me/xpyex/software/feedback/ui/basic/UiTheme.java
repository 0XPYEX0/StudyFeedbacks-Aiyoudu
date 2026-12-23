package me.xpyex.software.feedback.ui.basic;

import java.awt.Color;
import java.awt.Font;

/**
 * 界面统一样式常量：字体、颜色集中管理，避免各对话框硬编码。
 */
public final class UiTheme {
    public static final String FONT_FAMILY = "微软雅黑";
    /**
     * 搜索匹配高亮（深绿）
     */
    public static final Color HIGHLIGHT = new Color(0, 100, 0);
    /**
     * 警示值（如剩余课次不足）
     */
    public static final Color DANGER = new Color(200, 0, 0);
    /**
     * 次要/未匹配文字
     */
    public static final Color MUTED = Color.GRAY;

    private UiTheme() {
    }

    public static Font plain(int size) {
        return new Font(FONT_FAMILY, Font.PLAIN, size);
    }

    public static Font bold(int size) {
        return new Font(FONT_FAMILY, Font.BOLD, size);
    }
}
