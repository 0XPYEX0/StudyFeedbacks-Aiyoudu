package me.xpyex.software.feedback.data;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * 全局 AI 相关配置(对应 config/ai.json)
 * <p>
 * 字段初始值即 JSON 中缺少该字段(或整个文件不存在)时的默认值。
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor(staticName = "of")
public class AiConfig {
    /**
     * 生成 AI 反馈时合并的"最近几条历史反馈"条数
     */
    private int historyCount = 3;
    /**
     * 生成 AI 任务单时读取的最近上课任务次数
     */
    private int taskLessonCount = 3;
    /**
     * 生成 AI 任务单时读取的最近考试次数
     */
    private int taskExamCount = 3;

    /**
     * 将各数值限制在合法范围(非负)
     */
    public AiConfig normalize() {
        historyCount = Math.max(0, historyCount);
        taskLessonCount = Math.max(0, taskLessonCount);
        taskExamCount = Math.max(0, taskExamCount);
        return this;
    }
}
