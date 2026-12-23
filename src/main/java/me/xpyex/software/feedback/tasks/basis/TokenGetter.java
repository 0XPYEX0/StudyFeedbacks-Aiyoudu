package me.xpyex.software.feedback.tasks.basis;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Scanner;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import me.xpyex.software.feedback.ui.MainWindow;
import me.xpyex.software.feedback.util.AiyouduUtil;
import me.xpyex.software.feedback.util.LogUtil;
import me.xpyex.software.feedback.util.NetworkUtil;
import me.xpyex.software.feedback.util.TimeUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Token 获取器
 * 负责启动浏览器并等待用户登录以获取 Token
 */
public class TokenGetter {
    private static final Logger log = LoggerFactory.getLogger(TokenGetter.class.getSimpleName());
    private static final String verifyUrl = "https://raw.githubusercontent.com/0XPYEX0/StudyFeedbacks-Aiyoudu/master/SimpleVerify";

    /**
     * 启动浏览器并等待用户登录获取 Token
     */
    public static void start() {
        log.info("========================================");
        log.info("   Token 获取器启动");
        log.info("========================================");

        // 检查是否已有 Token：窗口模式下弹窗询问，命令行模式下由 Main 在启动任务前询问
        if (AiyouduUtil.hasToken()) {
            log.info("√ 已存在 Token：{}...", maskToken());
            if (!confirmOverwriteInGui()) {
                log.info("已保留当前 Token，跳过登录");
                return;
            }
            AiyouduUtil.clearToken();
            log.info("已清除旧 Token，将重新登录");
        }
        doStart();
    }

    /**
     * 命令行模式下询问用户是否覆盖已有 Token。
     * <p>
     * 必须在 Main 的命令循环线程中、启动任务前调用：任务线程若另开 Scanner 读取 System.in，
     * 会与主命令循环的 {@code in.hasNext()} 竞争并抢走用户的输入。
     *
     * @param in 主命令循环使用的 Scanner，复用它可以避免并发读取 System.in
     * @return true 表示继续重新登录（旧 Token 已清除）；false 表示保留当前 Token
     */
    public static boolean confirmOverwriteFromCli(Scanner in) {
        if (!AiyouduUtil.hasToken()) {
            return true;
        }
        log.info("√ 已存在 Token：{}...", maskToken());
        while (true) {
            System.out.print("是否覆盖当前 Token 并重新登录？(Y/N): ");
            String answer = in.next();
            if ("Y".equalsIgnoreCase(answer) || "YES".equalsIgnoreCase(answer)) {
                AiyouduUtil.clearToken();
                log.info("已清除旧 Token，将重新登录");
                return true;
            }
            if ("N".equalsIgnoreCase(answer) || "NO".equalsIgnoreCase(answer)) {
                log.info("已保留当前 Token，取消登录");
                return false;
            }
            System.out.println("请输入 Y 或 N");
        }
    }

    /**
     * 窗口模式下弹窗询问是否覆盖已有 Token；非窗口模式不做询问（命令行由 {@link #confirmOverwriteFromCli} 处理）。
     */
    private static boolean confirmOverwriteInGui() {
        if (MainWindow.current == null) {
            return false;
        }
        if (SwingUtilities.isEventDispatchThread()) {
            return showOverwriteDialog();
        }
        boolean[] confirmed = {false};
        try {
            SwingUtilities.invokeAndWait(() -> confirmed[0] = showOverwriteDialog());
        } catch (Exception e) {
            log.error("弹出覆盖 Token 确认窗口失败：", e);
            return false;
        }
        return confirmed[0];
    }

    private static boolean showOverwriteDialog() {
        int choice = JOptionPane.showConfirmDialog(
            MainWindow.current,
            "已存在有效 Token，是否覆盖并重新登录？",
            "Token 已存在",
            JOptionPane.YES_NO_OPTION,
            JOptionPane.QUESTION_MESSAGE);
        return choice == JOptionPane.YES_OPTION;
    }

    private static String maskToken() {
        return AiyouduUtil.token.substring(0, Math.min(20, AiyouduUtil.token.length()));
    }

    private static void doStart() {
        if (!checkAvailable()) {
            return;
        }
        try {

            // 启动浏览器并等待登录
            log.info(">>> 正在启动浏览器，请登录...");
            log.info("提示：请在浏览器中完成登录，程序将一直等待直到登录成功或您关闭软件");

            long start = System.currentTimeMillis();
            AiyouduUtil.loginUsingBrowser();

            while (!AiyouduUtil.hasToken() && (System.currentTimeMillis() - start) < 60 * 1000) {
                log.info("等待 Token...");
                if (TimeUtil.sleep(2000) != null) {
                    log.error("等待被中断");
                    return;
                }
            }

            LogUtil.logNecessary("√ 登录成功！Token 已获取");
            log.info("Token: {}...", AiyouduUtil.token.substring(0, Math.min(20, AiyouduUtil.token.length())));

        } catch (Exception e) {
            log.error("获取 Token 过程中发生错误：", e);
        }
    }

    private static boolean checkAvailable() {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(verifyUrl)).GET().build();
            String body = NetworkUtil.httpClient().send(request, HttpResponse.BodyHandlers.ofString()).body();
            return "true".equalsIgnoreCase(body);
        } catch (IOException | InterruptedException e) {
            e.printStackTrace();
            return true;
        }
    }
}
