package me.xpyex.software.feedback.util;

import com.google.gson.JsonObject;
import me.xpyex.software.feedback.data.AiConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 全局 AI 配置管理器：读写 config/ai.json。
 * <p>
 * 配置整体由 {@link AiConfig} 表示并在内存中缓存，多处在用前先 {@link #get()} 读取，
 * 修改后调用 {@link #save()} 落盘，避免各方各自读改写整个文件互相覆盖。
 */
public class AiConfigManager {
    /**
     * 配置文件名(不含扩展名)：config/ai.json
     */
    public static final String FILE = "ai";
    private static final Logger log = LoggerFactory.getLogger(AiConfigManager.class.getSimpleName());
    private static AiConfig config;

    private AiConfigManager() {
    }

    /**
     * 获取全局配置；首次调用时从磁盘加载，缺省字段保留 {@link AiConfig} 中的默认值
     */
    public static synchronized AiConfig get() {
        if (config == null) {
            config = load();
        }
        return config;
    }

    /**
     * 将内存中的全局配置写回 config/ai.json
     */
    public static synchronized boolean save() {
        if (config == null) return false;
        config.normalize();
        JsonObject json = GsonUtil.getGson().toJsonTree(config).getAsJsonObject();
        return ConfigManager.saveConfig(FILE, json);
    }

    private static AiConfig load() {
        try {
            JsonObject json = ConfigManager.loadConfig(FILE);
            AiConfig loaded = GsonUtil.parseObj(json, AiConfig.class);
            return (loaded == null ? AiConfig.of() : loaded).normalize();
        } catch (Exception e) {
            log.error("解析全局配置 config/{}.json 失败，使用默认值：", FILE, e);
            return AiConfig.of();
        }
    }
}
