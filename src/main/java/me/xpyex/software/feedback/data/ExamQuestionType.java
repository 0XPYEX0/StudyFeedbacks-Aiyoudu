package me.xpyex.software.feedback.data;

import java.util.Arrays;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 英语考试题型(阅读细分到 A / B / C / D 篇)。
 * <p>
 * 存储时以 {@link #name}(展示名)作为 key，便于人工查看 JSON。
 */
@AllArgsConstructor
public enum ExamQuestionType {
    LISTENING("听力", false),
    READING_A("阅读A篇", true),
    READING_B("阅读B篇", true),
    READING_C("阅读C篇", true),
    READING_D("阅读D篇", true),
    SEVEN_CHOOSE_FIVE("七选五", false),
    CLOZE("完形填空", false),
    GRAMMAR_FILL("语法填空", false),
    WORD_FILL("选词填空", false),
    SINGLE_CHOICE("单项选择", false),
    TASK_READING("任务型阅读", false),
    DIALOGUE("补全对话", false),
    WRITING("作文", false),
    CONTINUATION_WRITING("读后续写", false);

    @Getter
    private final String name;
    /**
     * 是否属于阅读四篇(用于计算四篇平均正确率)
     */
    @Getter
    private final boolean reading;

    /**
     * 阅读四篇题型(A/B/C/D)
     */
    public static List<ExamQuestionType> readingTypes() {
        return Arrays.stream(values()).filter(ExamQuestionType::isReading).toList();
    }
}
