package me.xpyex.software.feedback.tasks.ai;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import me.xpyex.software.feedback.data.ExamQuestionType;
import me.xpyex.software.feedback.data.StudentExamHistory;
import me.xpyex.software.feedback.data.StudentExamHistory.ExamRecord;
import me.xpyex.software.feedback.data.StudentExamHistory.Section;
import me.xpyex.software.feedback.exam.ExamHistoryManager;
import me.xpyex.software.feedback.packet.both.StudentInfo;
import me.xpyex.software.feedback.packet.in.FinishedTaskPanel;
import me.xpyex.software.feedback.schedule.ScheduleManager;
import me.xpyex.software.feedback.tasks.feedback.StudentInfoCollector;
import me.xpyex.software.feedback.util.AiConfigManager;
import me.xpyex.software.feedback.util.AiyouduUtil;
import me.xpyex.software.feedback.util.LogUtil;
import me.xpyex.software.feedback.util.TimeUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * AI 任务单生成器：
 * 读取学生最近 n 次上课任务完成情况 + 最近 n 次已记录考试情况，作为素材交给 AI(提示词来自 AI/taskprompt.txt)。
 * <p>
 * 两个 n 值全局配置在 config/ai.json 的 taskLessonCount / taskExamCount 字段。
 */
public class TaskSheetGenerator {
    /**
     * AI 任务单提示词文件(位于 AI 目录)
     */
    public static final String PROMPT_FILE = "taskprompt.txt";
    private static final Logger log = LoggerFactory.getLogger(TaskSheetGenerator.class.getSimpleName());

    // ==================== 全局可配置的 n 值 ====================

    public static int getLessonCount() {
        return AiConfigManager.get().getTaskLessonCount();
    }

    public static void setLessonCount(int n) {
        AiConfigManager.get().setTaskLessonCount(n);
        AiConfigManager.save();
    }

    public static int getExamCount() {
        return AiConfigManager.get().getTaskExamCount();
    }

    public static void setExamCount(int n) {
        AiConfigManager.get().setTaskExamCount(n);
        AiConfigManager.save();
    }

    // ==================== 生成任务单 ====================

    /**
     * 整理素材并请求 AI 生成任务单；提示词缺失/为空或 AI 无响应时抛 IOException
     */
    public static String generate(StudentInfo student, int lessonCount, int examCount) throws IOException {
        String prompt = DeepSeekClient.readRequiredFile("AI任务单提示词", PROMPT_FILE);
        if (prompt.isEmpty()) {
            throw new IOException("AI任务单提示词文件为空：" + PROMPT_FILE);
        }
        String material = buildMaterial(student, lessonCount, examCount);
        LogUtil.logNecessary("AI任务单素材已整理({} 字)，正在发送给 AI…", material.length());
        log.debug("AI任务单素材：\n{}", material);

        String response = DeepSeekClient.chat(prompt, material);
        if (response == null || response.isBlank()) {
            throw new IOException("AI 未返回内容，请检查 AI 配置与网络(详见控制台日志)");
        }
        return response;
    }

    /**
     * 组装发送给 AI 的学生学情素材
     */
    public static String buildMaterial(StudentInfo student, int lessonCount, int examCount) {
        StringBuilder sb = new StringBuilder();
        sb.append("### 学生信息\n");
        sb.append("姓名：").append(student.getRealName() == null ? "" : student.getRealName()).append("\n");
        if (student.getGradeValue() != null && !student.getGradeValue().isBlank()) {
            sb.append("年级：").append(student.getGradeValue()).append("\n");
        }

        appendLessonSection(sb, student, lessonCount);
        appendExamSection(sb, student, examCount);
        return sb.toString().trim();
    }

    private static void appendLessonSection(StringBuilder sb, StudentInfo student, int lessonCount) {
        sb.append("\n### 最近 ").append(lessonCount).append(" 次上课任务完成情况(按时间从近到远)\n");
        if (lessonCount <= 0) {
            sb.append("(不读取上课任务记录)\n");
            return;
        }
        if (!AiyouduUtil.hasToken()) {
            sb.append("(未获取 Token，无法读取上课任务数据)\n");
            return;
        }

        List<LocalDate> days;
        try {
            days = ScheduleManager.recentAttendanceDays(student.getStudentId(), lessonCount);
        } catch (Exception e) {
            log.error("获取学生 {} 上课日期失败：", student.getRealName(), e);
            sb.append("(获取上课日期失败)\n");
            return;
        }
        if (days.isEmpty()) {
            sb.append("(暂无上课记录)\n");
            return;
        }

        for (LocalDate day : days) {
            String iso = TimeUtil.toIso(day);
            sb.append("[").append(iso).append("]\n");
            FinishedTaskPanel task = null;
            try {
                task = StudentInfoCollector.getStudentFinished(student.getStudentId(), iso, iso);
            } catch (Exception e) {
                log.error("获取学生 {} {} 任务完成情况失败：", student.getRealName(), iso, e);
            }
            if (task == null) {
                sb.append("(该日任务数据获取失败或暂无记录)\n");
            } else {
                sb.append(StudentInfoCollector.formatTaskCompletion(task)).append("\n");
            }
            sb.append("\n");
        }
    }

    private static void appendExamSection(StringBuilder sb, StudentInfo student, int examCount) {
        sb.append("\n### 最近 ").append(examCount).append(" 次考试情况(按时间从近到远)\n");
        if (examCount <= 0) {
            sb.append("(不读取考试记录)\n");
            return;
        }
        List<ExamRecord> exams = ExamHistoryManager.recent(student, examCount);
        if (exams.isEmpty()) {
            sb.append("(暂无考试记录)\n");
            return;
        }
        for (ExamRecord exam : exams) {
            sb.append("[").append(exam.getDate() == null ? "未知日期" : exam.getDate()).append("] ")
                .append(exam.getTitle() == null ? "" : exam.getTitle()).append("\n");
            for (ExamQuestionType type : ExamQuestionType.values()) {
                Section section = exam.sectionOf(type);
                if (section == null) continue;
                if (section.getTotal() <= 0 && section.getScore() <= 0 && section.getCorrect() <= 0) continue;
                sb.append("- ").append(type.getName())
                    .append("：总题数 ").append(section.getTotal())
                    .append("，本题型总分 ").append(formatScore(section.getScore()))
                    .append("，答对 ").append(section.getCorrect())
                    .append("，正确率 ").append(StudentExamHistory.formatRate(section.correctRate()))
                    .append("\n");
            }
            Double readingAvg = exam.readingAverageRate();
            if (readingAvg != null) {
                sb.append("- 阅读四篇平均正确率：").append(StudentExamHistory.formatRate(readingAvg)).append("\n");
            }
            sb.append("\n");
        }
    }

    private static String formatScore(double score) {
        if (score == Math.rint(score)) return String.valueOf((long) score);
        return String.valueOf(score);
    }
}
