package me.xpyex.software.feedback.exam;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import me.xpyex.software.feedback.data.StudentExamHistory;
import me.xpyex.software.feedback.data.StudentExamHistory.ExamRecord;
import me.xpyex.software.feedback.packet.both.StudentInfo;
import me.xpyex.software.feedback.util.StudentFileStore;

/**
 * 考试记录管理器：读写 data/exam/{真实姓名}_{studentId}.json。
 * <p>
 * 记录按考试日期倒序排列(最近的在前)，供「AI任务单」读取最近 n 次考试情况。
 */
public class ExamHistoryManager {
    /**
     * 考试记录存储目录
     */
    public static final String DIR = "data/exam/";
    /**
     * 按日期倒序(日期为空排最后)
     */
    public static final Comparator<ExamRecord> NEWEST_FIRST =
        Comparator.comparing((ExamRecord r) -> r.getDate() == null ? "" : r.getDate())
            .reversed();
    private static final StudentFileStore STORE = StudentFileStore.of(DIR, "");

    private ExamHistoryManager() {
    }

    /**
     * 读取某学生的考试记录；无文件返回 null
     */
    public static StudentExamHistory load(StudentInfo student) {
        if (student == null) return null;
        return loadByStudentId(student.getStudentId());
    }

    /**
     * 读取或返回空记录(studentId / realName 已设)
     */
    public static StudentExamHistory loadOrEmpty(StudentInfo student) {
        StudentExamHistory history = load(student);
        if (history == null) {
            history = StudentExamHistory.of()
                          .setStudentId(student.getStudentId())
                          .setRealName(student.getRealName());
        }
        normalize(history);
        return history;
    }

    private static StudentExamHistory loadByStudentId(int studentId) {
        File file = STORE.locate(studentId);
        if (file == null) return null;
        StudentExamHistory history = STORE.load(file, StudentExamHistory.class);
        if (history == null) return null;
        history.setStudentId(studentId);
        normalize(history);
        return history;
    }

    private static void normalize(StudentExamHistory history) {
        if (history.getExams() == null) history.setExams(new ArrayList<>());
        for (ExamRecord record : history.getExams()) {
            if (record.getSections() == null) record.setSections(new LinkedHashMap<>());
        }
        sortNewestFirst(history.getExams());
    }

    /**
     * 按日期倒序排序
     */
    public static void sortNewestFirst(List<ExamRecord> exams) {
        if (exams == null) return;
        exams.sort(NEWEST_FIRST);
    }

    /**
     * 保存某学生的考试记录(自动补全 id/姓名并排序)
     */
    public static boolean save(StudentInfo student, StudentExamHistory history) {
        if (student == null || history == null) return false;
        history.setStudentId(student.getStudentId());
        history.setRealName(student.getRealName());
        normalize(history);
        File file = STORE.fileFor(history.getRealName(), history.getStudentId());
        return STORE.save(file, history);
    }

    /**
     * 取最近 n 次考试(按日期从近到远)，n <= 0 返回空
     */
    public static List<ExamRecord> recent(StudentInfo student, int n) {
        if (student == null || n <= 0) return List.of();
        StudentExamHistory history = load(student);
        if (history == null || history.getExams() == null) return List.of();
        List<ExamRecord> sorted = new ArrayList<>(history.getExams());
        sorted.sort(NEWEST_FIRST);
        return sorted.subList(0, Math.min(n, sorted.size()));
    }

    /**
     * 按对象身份移除记录(弹窗编辑/删除时使用)
     */
    public static boolean removeByIdentity(List<ExamRecord> exams, ExamRecord target) {
        if (exams == null || target == null) return false;
        for (int i = 0; i < exams.size(); i++) {
            if (exams.get(i) == target) {
                exams.remove(i);
                return true;
            }
        }
        return false;
    }

    /**
     * 按对象身份查找下标；找不到返回 -1
     */
    public static int indexOfIdentity(List<ExamRecord> exams, ExamRecord target) {
        if (exams == null || target == null) return -1;
        for (int i = 0; i < exams.size(); i++) {
            if (exams.get(i) == target) return i;
        }
        return -1;
    }

    /**
     * 用于日志展示的简短描述
     */
    public static String describe(ExamRecord record) {
        if (record == null) return "";
        return "[" + (record.getDate() == null ? "未知日期" : record.getDate()) + "] "
                   + Objects.toString(record.getTitle(), "");
    }
}
