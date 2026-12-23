package me.xpyex.software.feedback.tasks.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import me.xpyex.software.feedback.util.GsonUtil;
import me.xpyex.software.feedback.util.NetworkUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * DeepSeek 对话客户端(从 DeepSeekAnalyzer 抽离，供各处复用)。
 * <p>
 * 负责读取 AI/api.txt、AI/key.txt、AI/model.txt 并发送「system 提示词 + user 内容」对话请求，
 * 返回 AI 输出文本；提示词由调用方自行准备，本类不关心业务语义。
 */
public final class DeepSeekClient {
    /**
     * AI 配置根目录
     */
    public static final File FOLDER = new File("AI");
    public static final String API_URL_FILE = "api.txt";
    public static final String API_KEY_FILE = "key.txt";
    public static final String MODEL_FILE = "model.txt";
    private static final Logger log = LoggerFactory.getLogger(DeepSeekClient.class.getSimpleName());

    private DeepSeekClient() {
    }

    /**
     * 加载 API 地址 / 密钥 / 模型配置；文件缺失时抛 IOException
     */
    public static Config loadConfig() throws IOException {
        log.info("正在加载 AI 配置文件...");

        String apiUrl = readRequiredFile("API 配置", API_URL_FILE);
        log.info("API 地址：{}", apiUrl);

        String apiKey = readRequiredFile("API 密钥", API_KEY_FILE);
        log.info("API 密钥：{}...", apiKey.substring(0, Math.min(10, apiKey.length())));

        String model = readRequiredFile("模型", MODEL_FILE);
        log.info("模型：{}", model);

        return new Config(apiUrl, apiKey, model);
    }

    /**
     * 读取 AI 目录下必需的配置文件内容；不存在时抛 IOException
     */
    public static String readRequiredFile(String label, String fileName) throws IOException {
        File file = new File(FOLDER, fileName);
        if (!file.exists()) {
            throw new IOException(label + "文件不存在：" + fileName);
        }
        return Files.readString(file.toPath(), StandardCharsets.UTF_8).trim();
    }

    /**
     * 使用给定配置发起一次对话；失败时记录日志并返回空串
     */
    public static String chat(Config config, String systemPrompt, String userContent) {
        try {
            log.info("正在发送请求到 DeepSeek API...");

            // 构建请求体 - prompt 作为 system，文件内容作为 user
            JsonObject requestJson = new JsonObject();
            requestJson.addProperty("model", config.model());
            JsonArray messages = new JsonArray();
            messages.add(chatMessage("system", systemPrompt));
            messages.add(chatMessage("user", userContent));
            requestJson.add("messages", messages);
            requestJson.addProperty("stream", false);
            String requestBody = GsonUtil.toJsonStr(requestJson, false);

            // 构建 HTTP POST 请求
            HttpRequest request = HttpRequest.newBuilder()
                                      .uri(URI.create(config.apiUrl()))
                                      .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                                      .header("Content-Type", "application/json")
                                      .header("Authorization", "Bearer " + config.apiKey())
                                      .build();

            // 发送请求
            HttpResponse<String> response = NetworkUtil.httpClient().send(request, HttpResponse.BodyHandlers.ofString());

            int statusCode = response.statusCode();
            String responseBody = response.body();

            if (statusCode == 200) {
                log.info("√ DeepSeek API 请求成功");
                // 解析响应，提取 content
                return extractContent(responseBody);
            } else {
                log.error("✗ DeepSeek API 请求失败，状态码：{}", statusCode);
                log.error("响应内容：{}", responseBody);
            }
        } catch (Exception e) {
            log.error("发送 DeepSeek 请求时发生错误：", e);
        }

        return "";
    }

    /**
     * 便捷方法：自动加载配置并发起对话；配置缺失等异常记录日志并返回空串
     */
    public static String chat(String systemPrompt, String userContent) {
        try {
            return chat(loadConfig(), systemPrompt, userContent);
        } catch (Exception e) {
            log.error("发送 DeepSeek 请求时发生错误：", e);
            return "";
        }
    }

    private static JsonObject chatMessage(String role, String content) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", content);
        return message;
    }

    /**
     * 从 DeepSeek 响应中提取 content
     */
    private static String extractContent(String jsonResponse) {
        try {
            JsonObject jsonObj = GsonUtil.parseJsonObj(jsonResponse);

            if (jsonObj.has("choices")) {
                JsonArray choices = jsonObj.getAsJsonArray("choices");
                if (!choices.isEmpty()) {
                    JsonObject choice = choices.get(0).getAsJsonObject();
                    if (choice.has("message")) {
                        JsonObject message = choice.getAsJsonObject("message");
                        if (message.has("content")) {
                            return message.get("content").getAsString();
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.error("解析 DeepSeek 响应失败：", e);
            log.error(jsonResponse);
        }

        return "";
    }

    /**
     * AI 连接配置
     */
    public record Config(String apiUrl, String apiKey, String model) {
    }
}
