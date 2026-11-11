package me.xpyex.software.feedback.packet.util;

import lombok.AllArgsConstructor;
import lombok.Getter;

@AllArgsConstructor
public enum PrintingFinishedType {
    NOT_FINISHED(1),  // 待反馈
    FINISHED_ONLINE(3),  // 平板已读
    FINISHED_PAPER(2);  // 纸面已读

    @Getter
    private final int id;
}
