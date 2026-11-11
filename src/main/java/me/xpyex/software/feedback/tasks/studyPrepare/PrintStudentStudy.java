package me.xpyex.software.feedback.tasks.studyPrepare;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import lombok.experimental.ExtensionMethod;
import me.xpyex.software.feedback.data.StudyConfig;
import me.xpyex.software.feedback.packet.both.StudentInfo;
import me.xpyex.software.feedback.packet.in.AYDResponse;
import me.xpyex.software.feedback.packet.in.StudyContentInfo;
import me.xpyex.software.feedback.packet.out.ApplyStudentCard;
import me.xpyex.software.feedback.packet.out.MergePdf;
import me.xpyex.software.feedback.packet.out.PrintListening;
import me.xpyex.software.feedback.packet.out.PrintStudy;
import me.xpyex.software.feedback.packet.out.RecoverDay;
import me.xpyex.software.feedback.packet.out.RecoverMonth;
import me.xpyex.software.feedback.packet.util.PrintingFinishedType;
import me.xpyex.software.feedback.packet.util.PrintingStudyType;
import me.xpyex.software.feedback.packet.util.StudyContentsUtil;
import me.xpyex.software.feedback.study.StudyConfigManager;
import me.xpyex.software.feedback.tasks.basis.StudentReader;
import me.xpyex.software.feedback.tasks.basis.StudentUpdater;
import me.xpyex.software.feedback.util.AiyouduUtil;
import me.xpyex.software.feedback.util.GsonUtil;
import me.xpyex.software.feedback.util.LogUtil;
import me.xpyex.software.feedback.util.NetworkUtil;
import me.xpyex.software.feedback.util.TimeUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 学生批量打印学案任务。
 * <p>
 * 打印篇数以每个学生的「学案设置」为准（data/study/{姓名}_{studentId}.json），
 * 不再读取全局 config/print.json。单生流程：
 * <ol>
 *     <li>若为按日结算卡且有剩余天数，先退掉剩余天数（沿用）</li>
 *     <li>按月续费一个月</li>
 *     <li>临时把班级改为分组名以便学案上突出 → 按题型分类打印，同题型 PrintMerge 合并出 PDF → 恢复原班级</li>
 *     <li>根据学案设置里的 refundMonth 决定是否回收（退掉）刚续的月卡</li>
 * </ol>
 */
@ExtensionMethod(AiyouduUtil.class)
public class PrintStudentStudy {
    private static final Logger log = LoggerFactory.getLogger(PrintStudentStudy.class.getSimpleName());
    /**
     * 每份最多可包含的文章篇数
     */
    private static final int ARTICLES_PER_COPY = 2;

    /**
     * GUI 选中的学生列表，为 null 表示处理全部在读学生
     */
    private static List<StudentInfo> selectedStudents = null;

    private static Map<Integer, String> printFailReasons = new ConcurrentHashMap<>();  // 学生ID, 失败原因

    /**
     * 启动批量处理流程（处理全部在读学生）
     */
    public static void start() {
        startWithStudents(null);
    }

    /**
     * 启动批量处理流程（支持 GUI 选中学生）
     *
     * @param students GUI 选中的学生列表，为 null 则处理所有学生
     */
    public static void startWithStudents(List<StudentInfo> students) {
        selectedStudents = students;

        LogUtil.line();
        log.info("   学生批量打印任务启动");
        LogUtil.line();

        try {
            // 前置条件
            if (AiyouduUtil.token == null || AiyouduUtil.token.isEmpty()) {
                log.error("Token 不存在！请先执行【获取token】登录");
                return;
            }
            if (!StudentReader.hasStudents()) {
                log.error("没有学生数据！请先执行【读取学生】");
                return;
            }

            // 组装本次要处理的学生
            Map<Integer, StudentInfo> toProcess;
            if (selectedStudents != null && !selectedStudents.isEmpty()) {
                toProcess = selectedStudents.stream().collect(Collectors.toMap(StudentInfo::getStudentId, s -> s));
                log.info(">>> 使用选中学生 {} 名", toProcess.size());
            } else {
                toProcess = StudentReader.copyStudents();
                log.info(">>> 处理全部在读学生 {} 名", toProcess.size());
            }

            processAll(toProcess);

            LogUtil.line();
            log.info("   批量打印任务结束");
            LogUtil.line();
        } catch (Exception e) {
            log.error("批量打印过程中发生错误：", e);
        } finally {
            selectedStudents = null; // 清空
        }
    }

    private static void processAll(Map<Integer, StudentInfo> studentMap) {
        printFailReasons.clear();
        int total = studentMap.size();
        int done = 0, noConfig = 0, skipped = 0, failed = 0;

        for (StudentInfo student : studentMap.values()) {
            done++;
            LogUtil.line("-", 40);
            log.info("[{}/{}] 正在处理学生：{} [ID:{}]", done, total, student.getRealName(), student.getStudentId());

            StudyConfig config = StudyConfigManager.load(student);
            if (config == null) {
                log.info("  ✗ 该生未设置学案，跳过（请先在「学案设置」中配置题型篇数）");
                noConfig++;
                continue;
            }
            if (config.isEmpty()) {
                log.info("  ✗ 该生学案篇数全为 0，跳过");
                skipped++;
                continue;
            }

            try {
                processStudent(student, config);
                if (printFailReasons.containsKey(student.getStudentId())) {
                    log.info("学生 {} 打印学案出现异常: {}", student.getRealName(), printFailReasons.get(student.getStudentId()));
                    failed++;
                } else {
                    log.info("√ 学生 {} 处理完成", student.getRealName());
                }
            } catch (Exception e) {
                failed++;
                log.error("处理学生 {} 时发生异常：", student.getRealName(), e);
            }

            // 防止 API 限流
            TimeUtil.sleep(2000);
        }

        LogUtil.line();
        log.info("处理统计：总数 {}，成功 {}，无学案配置 {}，篇数为0 {}，异常 {}",
            total, total - noConfig - skipped - failed, noConfig, skipped, failed);
        printFailReasons.forEach((id, reason) -> {
            log.info("学生 " + StudentReader.getStudentById(id).getRealName() + ": " + reason);
        });
    }

    private static void processStudent(StudentInfo student, StudyConfig config) {
        log.info("  学案设置：{}", config.getTypeCountMap());
        log.info("  打印后退费（回收月卡）：{}", config.isRefundMonth());

        // 步骤 1: 按日结算卡有剩余天数先退费（沿用）
        handleCardTypeAndRefund(student);

        // 步骤 2: 按月续费
        rechargeOneMonth(student);

        // 步骤 3: 临时把班级改为组名以便学案上突出，打印后恢复（沿用既有逻辑：同步月卡类型与计费方式）
        String originClassName = student.getClassName();
        try {
            updateAndLog("临时修改班级为分组名",
                student.setClassName(student.getGroup())
                    .setCardType(StudentInfo.CardType.IN_MONTHS.getCardType())
                    .setBillingType(0));
            printByTypes(student, config);
        } finally {
            updateAndLog("恢复原班级",
                student.setClassName(originClassName)
                    .setCardType(StudentInfo.CardType.IN_MONTHS.getCardType())
                    .setBillingType(0));
        }

        // 步骤 4: 按学案设置决定是否回收刚续的月卡
        if (config.isRefundMonth()) {
            refundRechargedDays(student);
        } else {
            log.info("  √ 学案设置为不退费，保留该生月卡（真实续费一个月）");
        }
    }

    private static void updateAndLog(String action, StudentInfo updated) {
        AYDResponse response = StudentUpdater.updateStudentInfo(updated);
        if (response != null && response.isSuccess()) {
            log.info("  √ {}", action);
        } else {
            log.warn("  ! {}失败：{}", action, response == null ? "请求未返回有效响应" : response.getMessage());
        }
    }

    /**
     * 按题型分类打印：遍历学案设置的每种题型，按每份最多 2 篇拆份打印，
     * 再将刚生成的该题型学案 printId 通过 PrintMerge 合并成一个 PDF 下载。
     */
    private static void printByTypes(StudentInfo student, StudyConfig config) {
        Set<AYDResponse> pdfToMerge = new HashSet<>();
        config.getTypeCountMap().forEach((typeName, count) -> {
            if (count == null || count <= 0) {
                log.debug("  跳过题型 {}（篇数 {}）", typeName, count);
                return;
            }

            PrintingStudyType type = PrintingStudyType.getStudyTypeByName(typeName);
            if (type == null) {
                log.warn("  ! 未知题型：{}，已跳过", typeName);
                return;
            }

            int exists = queryPrintUrls(student, type, 10).size();
            if (exists > 6) {
                String reason = "题型 " + typeName + " 剩余篇幅 > 6";
                printFailReasons.put(student.getStudentId(),
                    printFailReasons.containsKey(student.getStudentId()) ?
                        printFailReasons.get(student.getStudentId()) + "|" + reason : reason);
                return;
            }
            AYDResponse singleTypeFinalUrl;
            int perCopy = type == PrintingStudyType.NORMAL_READ ? ARTICLES_PER_COPY : 1;
            if (type == PrintingStudyType.LISTENING) {
                singleTypeFinalUrl = printListeningStudy(student, count);
            } else {
                log.info("  → 按题型打印：{} × {} 篇", typeName, count);

                // 生成该题型的打印学案（每份最多 2 篇）
                int fullCopies = count / perCopy;
                int remainder = count % perCopy;
                for (int i = 0; i < fullCopies; i++) {
                    printCopy(student, perCopy, 1, type);
                }
                if (remainder > 0) {
                    printCopy(student, remainder, 1, type);
                }

                // 汇总该题型刚生成的学案，PrintMerge 合并下载
                Set<String> printLinks = queryPrintUrls(student, type, count);
                if (printLinks.isEmpty()) {
                    log.warn("  ! 未获取到题型 {} 的打印学案（可能未生成纸质版），跳过合并下载", typeName);
                    return;
                }
                singleTypeFinalUrl = PrintStudy.MergeStudySplit.url
                                         .postUrlWithToken(PrintStudy.MergeStudySplit.of()
                                                               .setType(1)  // 仅题目
                                                               .setStudentId(student.getStudentId() + "")
                                                               .addAll(printLinks))
                                         .toResponse();
            }
            if (singleTypeFinalUrl.isSuccess()) {
                log.info("  √ 题型 {} 学案合并完成", typeName);
                pdfToMerge.add(singleTypeFinalUrl);
            } else {
                log.warn("  ! 题型 {} 学案合并失败：{}", typeName, singleTypeFinalUrl.getMessage());
            }
            TimeUtil.sleep(1000);
        });

        if (!pdfToMerge.isEmpty()) {
            AYDResponse mergeResult = MergePdf.url.postUrlWithToken(MergePdf.of().addAll(
                pdfToMerge.stream()
                    .map(response -> response.getData().getAsString())
                    .collect(Collectors.toSet())
            )).toResponse();
            downloadPdf(mergeResult.getData().getAsString(), student, "所有题型合并结果");
        }
    }

    private static AYDResponse printListeningStudy(StudentInfo student, int count) {
        PrintListening packet = PrintListening.of().setStudentId(student.getStudentId() + "");
        ArrayList<String> links = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            AYDResponse response = PrintListening.queryListeningUrl.postUrlWithToken(packet).toResponse();
            if (response.isSuccess() && response.dataIsJsonObject()) {
                links.add(response.getDataAsJsonObject().get("printStudyUrl").getAsString());
            } else {
                LogUtil.logNecessary("打印 学生{} 的纸质学案 {} 过程出现错误，请注意", student.getRealName(), PrintingStudyType.LISTENING.getName());
            }
        }
        return MergePdf.url.postUrlWithToken(MergePdf.of().addAll(links)).toResponse();
    }

    /**
     * 发送一次打印学案请求（该题型的x"份"）
     */
    private static AYDResponse printCopy(StudentInfo student, int articleNum, int printNum, PrintingStudyType type) {
        PrintStudy printPacket = PrintStudy.of()
                                     .setStudentId(student.getStudentId())
                                     .setArticleNum(articleNum)
                                     .setPrintType(type.getId())
                                     .setGenerateAnalysis(false)
                                     .setGenerateAnswer(false)
                                     .setPrintNum(printNum);
        AYDResponse response = PrintStudy.url.postUrlWithToken(printPacket).toResponse();
        TimeUtil.sleep(500);
        if (response != null && response.isSuccess()) {
            log.info("  √ 已生成学案 {} 份（每份 {} 篇）", printNum, articleNum);
            return response;
        } else {
            log.warn("  ! 打印请求失败：{}", response == null ? "无响应" : response.getMessage());
        }
        return null;
    }

    /**
     * 拉取某学生某题型待反馈的学案 printUrl（用于合并）
     */
    private static Set<String> queryPrintUrls(StudentInfo student, PrintingStudyType type, int amount) {
        try {
            String url = StudyContentsUtil.getListStudyUrl(student, PrintingFinishedType.NOT_FINISHED, type, amount, null);
            AYDResponse response = url.getUrlWithToken().toResponse();
            if (response != null && response.isSuccess()) {
                return StudyContentsUtil.getStudyContents(response).stream()
                           .map(StudyContentInfo::getPrintStudyUrl)
                           .filter(Objects::nonNull)
                           .collect(Collectors.toCollection(LinkedHashSet::new));
            }
        } catch (Exception e) {
            log.error("  拉取题型 {} 的打印学案失败：", type.getName(), e);
        }
        return new LinkedHashSet<>();
    }

    /**
     * 下载合并后的 PDF 到 print/{分组}/{姓名}_{题型}_{原始文件名}
     */
    private static void downloadPdf(String pdfUrl, StudentInfo student, String typeName) {
        try {
            String group = student.getGroup() != null ? student.getGroup().trim() : "未分组";
            group = group.replaceAll("[/\\\\:*?\"<>|]", "_");

            // 从 URL 中提取原始文件名并去掉查询参数
            String fileName = pdfUrl.substring(pdfUrl.lastIndexOf('/') + 1);
            if (fileName.contains("?")) {
                fileName = fileName.substring(0, fileName.indexOf('?'));
            }
            fileName = student.getRealName() + "_" + typeName + "_" + fileName;

            File groupDir = new File("print", group);
            NetworkUtil.downloadFile(pdfUrl, groupDir, fileName);
        } catch (Exception e) {
            log.error("  ✗ 下载 PDF 时发生异常：", e);
        }
    }

    // ==================== 以下为沿用既有逻辑的续费/退费小步骤 ====================

    /**
     * 按日结算卡且有剩余天数 → 先退费
     */
    private static void handleCardTypeAndRefund(StudentInfo student) {
        int cardType = student.getCardType();
        int expireDay = student.getExpireDay();
        log.info("  课程卡类型：{}，剩余天数：{}", cardType, expireDay);

        // cardType: 1-体验，2-包月起步，3-按日结算
        if (cardType == StudentInfo.CardType.IN_DAYS.getCardType() && expireDay > 0) {
            log.info("  → 按日结算卡有剩余 {} 天，先执行退费...", expireDay);
            RecoverDay recoverDay = RecoverDay.of()
                                        .setStudentId(student.getStudentId())
                                        .setDay(expireDay);
            AYDResponse response = RecoverDay.url.postUrlWithToken(recoverDay).toResponse();
            if (response != null && response.isSuccess()) {
                log.info("  √ 退费请求已发送");
            } else {
                log.warn("  ! 退费响应异常");
            }
            TimeUtil.sleep(1000);
        } else {
            log.debug("  - 无需预退费（卡类型：{}，剩余天数：{}）", cardType, expireDay);
        }
    }

    /**
     * 对学生账号按月续费一个月
     */
    private static void rechargeOneMonth(StudentInfo student) {
        log.info("  → 正在按月续费一个月...");
        ApplyStudentCard rechargePacket = ApplyStudentCard.month(1).setStudentId(student.getStudentId());
        String requestJson = GsonUtil.toJsonStr(rechargePacket, false);
        String response = AiyouduUtil.postUrlWithToken(ApplyStudentCard.url, requestJson);
        if (response != null && !response.isEmpty()) {
            log.info("  √ 续费请求已发送");
        } else {
            log.error("  ✗ 续费请求失败");
        }
    }

    /**
     * 回收刚续的月卡（退费一个月）
     */
    private static void refundRechargedDays(StudentInfo student) {
        log.info("  → 正在回收月卡（退掉刚续的一个月）...");
        RecoverMonth recover = RecoverMonth.of()
                                   .setStudentId(student.getStudentId())
                                   .setMonth(1);
        String response = AiyouduUtil.postUrlWithToken(RecoverMonth.url, recover);
        if (response != null && !response.isEmpty()) {
            log.info("  √ 回收月卡请求已发送（1 个月）");
        } else {
            log.error("  ✗ 回收月卡请求失败");
        }
    }
}
