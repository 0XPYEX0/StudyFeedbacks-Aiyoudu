package me.xpyex.software.feedback.schedule;

import java.io.File;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import lombok.Getter;
import lombok.experimental.ExtensionMethod;
import me.xpyex.software.feedback.Main;
import me.xpyex.software.feedback.data.StudentSchedule;
import me.xpyex.software.feedback.packet.in.AYDResponse;
import me.xpyex.software.feedback.packet.in.StudentSignIn;
import me.xpyex.software.feedback.util.AiyouduUtil;
import me.xpyex.software.feedback.util.GsonUtil;
import me.xpyex.software.feedback.util.StudentFileStore;
import me.xpyex.software.feedback.util.TimeUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 课时配置管理器：读写 data/schedule/{真实姓名}_{studentId}.json。
 * <p>
 * 只保存「当前计费开始日期 + 总次数」；考勤(上课/请假)与月历已移除。
 */
@ExtensionMethod({AiyouduUtil.class, GsonUtil.class})
public class ScheduleManager {
    /**
     * 课时配置根目录
     */
    public static final String DIR = "data/schedule/";
    /**
     * 次数获取失败(网络/鉴权/被中断)的标记值：调用方不应将其当作真实次数，也不会写入缓存
     */
    public static final int COUNT_FAILED = -999;
    private static final Logger log = LoggerFactory.getLogger(ScheduleManager.class.getSimpleName());
    private static final StudentFileStore STORE = StudentFileStore.of(DIR, "");
    @Getter
    private static final Map<String, Integer> studentCount = new ConcurrentHashMap<>();  // 学生ID+日期, 剩余课时      避免一直远程get


    // ==================== 文件读写({真实姓名}_{studentId}.json) ====================

    public static boolean exists(int studentId) {
        return STORE.exists(studentId);
    }

    /**
     * 读取课时配置；文件不存在或解析失败返回 null
     */
    public static StudentSchedule load(int studentId) {
        File file = STORE.locate(studentId);
        if (file == null) return null;
        StudentSchedule schedule = STORE.load(file, StudentSchedule.class);
        if (schedule == null) return null;
        schedule.setStudentId(studentId);
        // 若文件内没存姓名，从文件名前缀推断(张三_442428.json -> 张三)
        if (schedule.getRealName() == null || schedule.getRealName().isBlank()) {
            String name = file.getName();
            int idx = name.lastIndexOf('_');
            if (idx > 0) {
                schedule.setRealName(name.substring(0, idx));
            }
        }
        if (schedule.getTotalLessons() < 0) schedule.setTotalLessons(0);
        return schedule;
    }

    /**
     * 保存课时配置(目录不存在自动创建)
     */
    public static boolean save(StudentSchedule schedule) {
        if (schedule == null) return false;
        if (schedule.getTotalLessons() < 0) schedule.setTotalLessons(0);
        return STORE.save(STORE.fileFor(schedule.getRealName(), schedule.getStudentId()), schedule);
    }

    // ==================== 剩余课次(数据来源待接入) ====================

    /**
     * 已上课次数。
     *
     * @param schedule 学生课时配置
     * @return 已上课次数
     */
    public static int attendedCount(StudentSchedule schedule) {
        if (schedule.getStartDate() == null) return 0;

        LocalDate chargeDate = TimeUtil.parseIso(schedule.getStartDate());
        return getStudyDaysAfterDate(schedule.getStudentId(), chargeDate, true);
    }

    private static int getStudyDayInMonth(int studentId, LocalDate afterDate, boolean includeTargetDay) {
        // 缓存 key 必须带上「是否包含当天」，否则剩余课次(含当天)和上次反馈至今(不含当天)会共用同一个值
        String cacheKey = TimeUtil.toIso(afterDate) + (includeTargetDay ? "#含" : "#不含");
        StudentSchedule schedule = load(studentId);
        if (schedule != null) {
            if (schedule.getCountsInMonthAfterDate() != null) {
                Integer i = schedule.getCountsInMonthAfterDate().get(cacheKey);
                if (i != null) {
                    if (Main.debug) log.info("[课时] 学生 {} 命中缓存：{} = {}", studentId, cacheKey, i);
                    return i;  // 没缓存的情况下应该去下面搜索
                }
            }
        }
        LocalDate computingMonth = afterDate.withDayOfMonth(1);  // 从第一天开始
        TimeUtil.sleep(100);  // 每一次缓一下，免得AYD死掉了
        AYDResponse response = StudentSignIn.url
                                   .replace("{$student}", studentId + "")
                                   .replace("{$monthFirstDay}", TimeUtil.toIso(computingMonth))  // 计算某个月的打卡天数
                                   .getUrlWithToken().toResponse();
        if (response == null) {
            if (Main.debug)
                log.error("[课时] 学生 {} 月份 {} 请求失败：响应为空(网络/鉴权问题)", studentId, computingMonth);
            return COUNT_FAILED;
        }
        if (response.isSuccess() && response.dataIsJsonObject()) {
            StudentSignIn studentSignIn = response.getDataAsJsonObject().parseObj(StudentSignIn.class);
            if (studentSignIn.getSignINList() == null || studentSignIn.getSignINList().isEmpty()) {
                if (Main.debug)
                    log.warn("[课时] 学生 {} 月份 {} 的 signINList 为空，按 0 次处理", studentId, computingMonth);
                return 0;  // 检测的这个月没有打卡，就不用算了
            }
            long count = studentSignIn.getSignINList().stream()
                             .filter(signIn -> (signIn.getBronzeCount() + signIn.getSilverCount() + signIn.getGoldCount()) > 0)  // 有打卡的日期
                             .filter(signIn -> {
                                 LocalDate day = TimeUtil.parseIso(signIn.getDay());
                                 if (day == null) return false;
                                 if (includeTargetDay && !afterDate.isAfter(day))
                                     return true;  // 需要包含当天，只需要 检查天<=打卡天 就可以了
                                 else if (!includeTargetDay && afterDate.isBefore(day))
                                     return true;  // 如果不用包含当天，那就 检查天<打卡天
                                 return false;
                             })  // 只要收费日期不在打卡期前面
                             .count();
            int toInt = ((Long) count).intValue();
            if (Main.debug) log.info("[课时] 学生 {} 月份 {}：起始={}，含当天={}，共 {} 次(响应 {} 条)",
                studentId, computingMonth, afterDate, includeTargetDay, toInt, studentSignIn.getSignINList().size());
            // 不是最终月的情况下才存，是当前月不能存，因为学生可能后面还来上课
            if (!isSameMonth(computingMonth, LocalDate.now()) && schedule != null) {
                if (schedule.getCountsInMonthAfterDate() == null) {
                    schedule.setCountsInMonthAfterDate(new HashMap<>());
                }
                schedule.getCountsInMonthAfterDate().put(cacheKey, toInt);
                save(schedule);
            }
            return toInt;
        }
        log.error("[课时] 学生 {} 月份 {} 请求失败：code={}, message={}",
            studentId, computingMonth, response.getCode(), response.getMessage());
        return COUNT_FAILED;
    }

    /**
     * 计算自从某日期后学生学习(打卡)了几天
     *
     * @param studentId 学生的ID
     * @param date      从该日期开始算
     * @return 上了几次课，或没上课为0
     */
    public static int getStudyDaysAfterDate(int studentId, LocalDate date, boolean includeTargetDay) {
        // 缓存 key 必须带上「是否包含当天」，否则剩余课次(含当天)和上次反馈至今(不含当天)会共用同一个值
        String key = studentId + " " + TimeUtil.toIso(date) + (includeTargetDay ? "#含" : "#不含");
        Integer cached = studentCount.get(key);
        if (cached != null) return cached;

        LocalDate firstMonth = date.withDayOfMonth(1);  // 收费那个月开始算

        LocalDate today = LocalDate.now();
        if (firstMonth.isAfter(today)) return 0;  // 今天之后的日期，那必然上了0次课

        int dates = 0;
        LocalDate computingMonth = firstMonth;
        while (!computingMonth.isAfter(today)) {  // 只要计算中的这个月份不在今天之后，就算
            if (Thread.currentThread().isInterrupted()) return COUNT_FAILED;  // 用户停止任务：不缓存
            boolean firstMonthOfDate = isSameMonth(date, computingMonth);
            // 首月从 date 开始算；后续月份整月都在 date 之后，如果不能传当月1号，再按“严格大于”过滤，
            // 否则每个月的 1 号都会被漏算
            int monthCount = getStudyDayInMonth(studentId,
                firstMonthOfDate ? date : computingMonth,
                // 和传入的date同一个月，就给date并且沿用是否含当天；不同月则整月都算
                !firstMonthOfDate || includeTargetDay);
            // 不是首月的情况下，必须传入true，否则每月第一天如果有上课会被吞掉
            if (monthCount == COUNT_FAILED) return COUNT_FAILED;  // 请求失败：不写入缓存，避免把失败结果永久当作真实次数
            dates += monthCount;
            computingMonth = computingMonth.plusMonths(1);  // 加一个月上去计算
        }
        studentCount.put(key, dates);
        return dates;
    }

    private static boolean isSameMonth(LocalDate date, LocalDate computingMonth) {
        return date.getYear() == computingMonth.getYear() && date.getMonth() == computingMonth.getMonth();
    }

    // ==================== 上课日期(打卡记录) ====================

    /**
     * 取某学生最近 n 次上课(打卡)日期，按时间从近到远排序。
     * <p>
     * 逐个往前查询月份，直到凑满 n 次或到达计费开始日期(无配置则最多回溯 6 个月)。
     * 网络/鉴权失败时跳过该月并记录日志。
     */
    public static List<LocalDate> recentAttendanceDays(int studentId, int n) {
        List<LocalDate> result = new ArrayList<>();
        if (n <= 0) return result;

        LocalDate today = LocalDate.now();
        StudentSchedule schedule = load(studentId);
        LocalDate lowerBound = schedule == null ? null : TimeUtil.parseIso(schedule.getStartDate());
        if (lowerBound == null) lowerBound = today.minusMonths(6);
        if (lowerBound.isAfter(today)) return result;

        LocalDate month = today.withDayOfMonth(1);
        LocalDate lowerMonth = lowerBound.withDayOfMonth(1);
        while (!month.isBefore(lowerMonth) && result.size() < n) {
            if (Thread.currentThread().isInterrupted()) break;
            List<LocalDate> days = signInDaysOfMonth(studentId, month);
            if (days != null) {
                days.sort(Comparator.reverseOrder());
                for (LocalDate day : days) {
                    if (day.isBefore(lowerBound) || day.isAfter(today)) continue;
                    result.add(day);
                    if (result.size() >= n) break;
                }
            } else {
                log.warn("[课时] 学生 {} 月份 {} 上课日期获取失败", studentId, month);
            }
            month = month.minusMonths(1);
        }
        return result;
    }

    /**
     * 查询某月有打卡记录的日期；请求失败返回 null
     */
    private static List<LocalDate> signInDaysOfMonth(int studentId, LocalDate month) {
        TimeUtil.sleep(100);  // 每一次缓一下，免得AYD死掉了
        AYDResponse response = StudentSignIn.url
                                   .replace("{$student}", studentId + "")
                                   .replace("{$monthFirstDay}", TimeUtil.toIso(month))
                                   .getUrlWithToken().toResponse();
        if (response == null || !response.isSuccess() || !response.dataIsJsonObject()) {
            if (Main.debug)
                log.error("[课时] 学生 {} 月份 {} 上课日期请求失败(网络/鉴权问题)", studentId, month);
            return null;
        }
        StudentSignIn studentSignIn = response.getDataAsJsonObject().parseObj(StudentSignIn.class);
        if (studentSignIn == null || studentSignIn.getSignINList() == null) return new ArrayList<>();

        Set<LocalDate> days = new HashSet<>();
        for (StudentSignIn signIn : studentSignIn.getSignINList()) {
            if (signIn == null) continue;
            if ((signIn.getBronzeCount() + signIn.getSilverCount() + signIn.getGoldCount()) <= 0) continue;
            LocalDate day = TimeUtil.parseIso(signIn.getDay());
            if (day != null) days.add(day);
        }
        return new ArrayList<>(days);
    }

    /**
     * 剩余课次 = 总次数 − 已上课次数(已上课次数来源见 {@link #attendedCount})
     */
    public static int remainingLessons(StudentSchedule schedule) {
        if (schedule == null) return 0;
        int attended = attendedCount(schedule);
        if (attended == COUNT_FAILED) return COUNT_FAILED;  // 考勤获取失败，透传失败标记
        return schedule.getTotalLessons() - attended;
    }
}
