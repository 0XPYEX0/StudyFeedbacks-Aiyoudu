package me.xpyex.software.feedback.packet.util;

import java.util.Arrays;
import lombok.AllArgsConstructor;
import lombok.Getter;

@AllArgsConstructor
public enum PrintingStudyType {
    NORMAL_READ(1, "精准阅读"),
    COMPLETION(5, "完形填空"),
    CHOOSE_FIVE_FROM_SEVEN(4, "七选五"),
    LISTENING(-999, "听力挑战"),
    STRENGTHEN_READ(20, "强化阅读"),
    FILLING_BLANKS(10, "语法填空");  // 完形填空
    //有其它的，我们暂时不需要处理，人工操作就行

    @Getter
    private int id;
    @Getter
    private String name;

    public static PrintingStudyType getStudyTypeByName(String name) {
        if (name == null || name.isEmpty()) return null;
        if (name.contains("精准")) {
            return NORMAL_READ;
        } else if (name.contains("完形")) {
            return COMPLETION;
        }
        return Arrays.stream(values())
                   .filter(type -> name.contains(type.getName()))
                   .findAny()
                   .orElse(null);
    }
}
