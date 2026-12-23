package me.xpyex.software.feedback.study;

import java.io.File;
import java.util.LinkedHashMap;
import me.xpyex.software.feedback.data.StudyConfig;
import me.xpyex.software.feedback.packet.both.StudentInfo;
import me.xpyex.software.feedback.util.StudentFileStore;

/**
 * 学案配置管理器：读写 config/study/{真实姓名}_{studentId}.json。
 * <p>
 * 文件名含真实姓名便于人工识别；当学生改名后仍能通过 "_studentId.json" 后缀兜底找到原配置。
 */
public class StudyConfigManager {
    /**
     * 学案配置根目录
     */
    public static final String DIR = "data/study/";
    private static final StudentFileStore STORE = StudentFileStore.of(DIR, "未命名");

    /**
     * 依据当前学生信息生成配置文件名（清理 Windows 非法字符）
     */
    public static File fileOf(StudentInfo student) {
        return STORE.fileFor(student.getRealName(), student.getStudentId());
    }

    public static File fileBySuffix(int studentId) {
        return new File(DIR + "_" + studentId + ".json");
    }

    /**
     * 读取某学生的学案配置；不存在返回 null
     */
    public static StudyConfig load(StudentInfo student) {
        if (student == null) return null;
        File exact = fileOf(student);
        if (exact.exists()) {
            return doLoad(exact, student);
        }
        // 学生改名后：扫目录用后缀兜底
        File found = STORE.locate(student.getStudentId());
        return found == null ? null : doLoad(found, student);
    }

    private static StudyConfig doLoad(File file, StudentInfo student) {
        StudyConfig config = STORE.load(file, StudyConfig.class);
        if (config == null) return null;
        if (config.getTypeCountMap() == null) config.setTypeCountMap(new LinkedHashMap<>());
        // 以最新学生信息覆盖 realName / studentId
        config.setStudentId(student.getStudentId());
        config.setRealName(student.getRealName());
        return config;
    }

    /**
     * 保存学案配置（自动以最新学生信息修正文件名对应的 id/姓名）
     */
    public static boolean save(StudentInfo student, StudyConfig config) {
        if (student == null || config == null) return false;
        config.setStudentId(student.getStudentId());
        config.setRealName(student.getRealName());
        return save(config);
    }

    /**
     * 按配置自身的 id/姓名落盘
     */
    public static boolean save(StudyConfig config) {
        if (config == null) return false;
        File file = STORE.fileFor(config.getRealName(), config.getStudentId());
        return STORE.save(file, config);
    }
}
