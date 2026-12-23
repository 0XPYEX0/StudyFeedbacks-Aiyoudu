package me.xpyex.software.feedback.util;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import lombok.AllArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 按学生维度存取 JSON 配置文件的通用仓库：{dir}/{真实姓名}_{studentId}.json。
 * <p>
 * 学生改名后可通过 "_{studentId}.json" 后缀扫描目录兜底定位；统一负责非法文件名字符清理、
 * 目录创建、UTF-8 读写与异常日志。
 */
public final class StudentFileStore {
    private static final Logger log = LoggerFactory.getLogger(StudentFileStore.class.getSimpleName());

    private final String dir;
    /**
     * 姓名为空时使用的文件名前缀（空串表示文件名形如 "_id.json"）
     */
    private final String defaultName;

    private StudentFileStore(String dir, String defaultName) {
        this.dir = dir.endsWith("/") ? dir : dir + "/";
        this.defaultName = defaultName;
    }

    public static StudentFileStore of(String dir, String defaultName) {
        return new StudentFileStore(dir, defaultName);
    }

    /**
     * 清理 Windows 文件名非法字符
     */
    public static String sanitize(String name) {
        if (name == null) return "";
        return name.replaceAll("[/\\\\:*?\"<>|]", "_").trim();
    }

    /**
     * 按姓名与 ID 生成配置文件路径
     */
    public File fileFor(String realName, int studentId) {
        String name = sanitize(realName);
        if (name.isEmpty()) name = defaultName;
        return new File(dir + (name.isEmpty() ? "" : name + "_") + studentId + ".json");
    }

    /**
     * 在目录中按 "_studentId.json" 后缀定位配置文件；不存在返回 null
     */
    public File locate(int studentId) {
        File dirFile = new File(dir);
        File[] files = dirFile.exists() ? dirFile.listFiles() : null;
        if (files == null) return null;
        String suffix = "_" + studentId + ".json";
        for (File f : files) {
            if (f.getName().endsWith(suffix)) return f;
        }
        return null;
    }

    public boolean exists(int studentId) {
        return locate(studentId) != null;
    }

    /**
     * 读取指定文件并反序列化；文件不存在或解析失败返回 null
     */
    public <T> T load(File file, Class<T> clazz) {
        if (file == null) return null;
        try {
            String content = Files.readString(file.toPath(), StandardCharsets.UTF_8);
            return GsonUtil.parseObj(content, clazz);
        } catch (Exception e) {
            log.error("读取学生配置失败：{}", file.getPath(), e);
            return null;
        }
    }

    /**
     * 按学生 ID 读取配置；不存在或解析失败返回 null
     */
    public <T> T load(int studentId, Class<T> clazz) {
        return load(locate(studentId), clazz);
    }

    /**
     * 将对象以格式化 JSON 写入指定文件（目录不存在自动创建）
     */
    public boolean save(File file, Object data) {
        if (file == null || data == null) return false;
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                log.error("创建目录失败：{}", parent.getPath());
                return false;
            }
            Files.writeString(file.toPath(), GsonUtil.toJsonStr(data, true), StandardCharsets.UTF_8);
            return true;
        } catch (Exception e) {
            log.error("保存学生配置失败：{}", file.getPath(), e);
            return false;
        }
    }
}
