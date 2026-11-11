package me.xpyex.software.feedback.packet.util;

import java.util.List;
import java.util.stream.Collectors;
import lombok.experimental.ExtensionMethod;
import me.xpyex.software.feedback.packet.both.StudentInfo;
import me.xpyex.software.feedback.packet.in.AYDResponse;
import me.xpyex.software.feedback.packet.in.StudyContentInfo;
import me.xpyex.software.feedback.packet.out.PrintListening;
import me.xpyex.software.feedback.util.AiyouduUtil;
import me.xpyex.software.feedback.util.GsonUtil;

@ExtensionMethod(AiyouduUtil.class)
public class StudyContentsUtil {
    // https://group.aiyoudu.cn/api2/student/study/applySupervisionPage?articleId=&studyType=1&current=1&size=12&readType=1&studentId=251838
    // articleId为文章ID，搜索时需要提供
    // studyType为完成情况，按照FinishedType枚举的ID操作
    // readType是文章类型，按照StudyType枚举的ID操作
    public static final String listStudyUrl =
        AiyouduUtil.apiUrl + "student/study/applySupervisionPage?" + String.join("&",
            "article={$article}",
            "studyType={$finishedType}",
            "readType={$studyType}",
            "current=1&size={$amount}",
            "studentId={$id}"
        );

    public static String getListStudyUrl(long studentId, PrintingFinishedType finishedType, PrintingStudyType studyType, int amount, Integer articleId) {
        if (studyType == PrintingStudyType.LISTENING) {
            return PrintListening.queryListeningUrl;
        }
        return listStudyUrl.replace("{$article}", articleId == null ? "" : articleId + "")
                   .replace("{$finishedType}", finishedType.getId() + "")
                   .replace("{$studyType}", studyType.getId() + "")
                   .replace("{$amount}", amount + "")
                   .replace("{$id}", studentId + "");
    }

    public static String getListStudyUrl(StudentInfo studentInfo, PrintingFinishedType finishedType, PrintingStudyType studyType, int amount, Integer articleId) {
        return getListStudyUrl(studentInfo.getStudentId(), finishedType, studyType, amount, articleId);
    }

    /**
     * 获取学生在单题型的平均难度
     *
     * @param studentId     学生的ID
     * @param finishedType  待反馈、平板已读、纸面已读
     * @param studyType     题型
     * @param averageAmount 向API查询的近期数量，可以通过反馈的数量来填写，例如单周完成8篇，就拉取近8篇处理
     * @return 学生在该题型的近期平均难度，取整。若为-1则失败
     */
    public static int getAverageDifficulty(long studentId, PrintingFinishedType finishedType, PrintingStudyType studyType, int averageAmount) {
        String url = getListStudyUrl(studentId, finishedType, studyType, averageAmount, null);
        AYDResponse response = url.getUrlWithToken().toResponse();
        if (response.isSuccess()) {
            try {
                return getStudyContents(response).stream()
                           .map(StudyContentInfo::getDifficulty)
                           .collect(Collectors.averagingInt(Integer::intValue))
                           .intValue();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        return -1;
    }

    public static List<StudyContentInfo> getStudyContents(AYDResponse response) {
        return response.getDataAsJsonObject().getAsJsonArray("records")
                   .asList().stream()
                   .map(e -> GsonUtil.parseObj(GsonUtil.toJsonStr(e.getAsJsonObject(), false), StudyContentInfo.class))
                   .toList();
    }
}
