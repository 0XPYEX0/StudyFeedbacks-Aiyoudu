package me.xpyex.software.feedback.ui.basic;

import java.awt.Component;
import javax.swing.JOptionPane;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.Document;

/**
 * Swing 常用样板封装（文档监听、提示弹窗等）。
 */
public final class UiUtil {
    private UiUtil() {
    }

    /**
     * 文本变化时执行回调，合并 Swing 的三方法 DocumentListener。
     */
    public static void onDocumentChange(Document document, Runnable action) {
        document.addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                action.run();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                action.run();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                action.run();
            }
        });
    }

    /**
     * 警告提示弹窗（标题：提示）
     */
    public static void warn(Component parent, String message) {
        JOptionPane.showMessageDialog(parent, message, "提示", JOptionPane.WARNING_MESSAGE);
    }

    /**
     * 错误提示弹窗（标题：错误）
     */
    public static void error(Component parent, String message) {
        JOptionPane.showMessageDialog(parent, message, "错误", JOptionPane.ERROR_MESSAGE);
    }

    /**
     * 普通信息弹窗
     */
    public static void info(Component parent, String message, String title) {
        JOptionPane.showMessageDialog(parent, message, title, JOptionPane.INFORMATION_MESSAGE);
    }
}
