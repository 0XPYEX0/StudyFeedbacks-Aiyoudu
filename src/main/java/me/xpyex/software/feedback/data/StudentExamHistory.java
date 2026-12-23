package me.xpyex.software.feedback.data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * 单个学生的考试记录(对应 data/exam/{真实姓名}_{studentId}.json)。
 * <p>
 * 每场考试记录日期、标题，以及各题型(按 {@link ExamQuestionType#getName()} 为 key)的
 * 总题数、分值、答对数量；正确率不落盘，展示/整理素材时按需计算。
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor(staticName = "of")
public class StudentExamHistory {
    private int studentId;
    /**
     * 冗余保存真实姓名，用于生成可读的文件名
     */
    private String realName;
    private List<ExamRecord> exams = new ArrayList<>();

    /**
     * 百分比展示(保留 1 位小数)；null 显示 —
     */
    public static String formatRate(Double rate) {
        if (rate == null) return "—";
        return String.format("%.1f%%", rate * 100);
    }

    @Data
    @Accessors(chain = true)
    @NoArgsConstructor(staticName = "of")
    public static class ExamRecord {
        /**
         * 考试日期(ISO yyyy-MM-dd)
         */
        private String date;
        /**
         * 考试标题
         */
        private String title;
        /**
         * 题型展示名 -> 该题型作答情况
         */
        private Map<String, Section> sections = new LinkedHashMap<>();

        /**
         * 取某题型的作答情况；未填写返回 null
         */
        public Section sectionOf(ExamQuestionType type) {
            if (sections == null) return null;
            return sections.get(type.getName());
        }

        /**
         * 阅读 A/B/C/D 四篇平均正确率(有数据的篇章简单平均)；均无数据返回 null
         */
        public Double readingAverageRate() {
            double sum = 0;
            int count = 0;
            for (ExamQuestionType type : ExamQuestionType.readingTypes()) {
                Section section = sectionOf(type);
                Double rate = section == null ? null : section.correctRate();
                if (rate != null) {
                    sum += rate;
                    count++;
                }
            }
            return count == 0 ? null : sum / count;
        }
    }

    @Data
    @Accessors(chain = true)
    @NoArgsConstructor(staticName = "of")
    public static class Section {
        /**
         * 总题数
         */
        private int total;
        /**
         * 该大题分值
         */
        private double score;
        /**
         * 答对数量
         */
        private int correct;

        /**
         * 正确率 = 答对数量 / 总题数；总题数 <= 0 返回 null
         */
        public Double correctRate() {
            if (total <= 0) return null;
            return Math.min(correct, total) / (double) total;
        }
    }
}
