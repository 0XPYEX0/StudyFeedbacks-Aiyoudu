package me.xpyex.software.feedback.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import me.xpyex.software.feedback.data.StudentFeedbackHistory;
import me.xpyex.software.feedback.data.StudentSchedule;
import me.xpyex.software.feedback.feedback.FeedbackHistoryManager;
import me.xpyex.software.feedback.packet.both.StudentInfo;
import me.xpyex.software.feedback.schedule.ScheduleManager;
import me.xpyex.software.feedback.tasks.ai.TaskSheetGenerator;
import me.xpyex.software.feedback.tasks.basis.StudentReader;
import me.xpyex.software.feedback.tasks.basis.TokenGetter;
import me.xpyex.software.feedback.tasks.feedback.DeepSeekAnalyzer;
import me.xpyex.software.feedback.tasks.feedback.StudentInfoCollector;
import me.xpyex.software.feedback.tasks.studyPrepare.PrintStudentStudy;
import me.xpyex.software.feedback.ui.basic.UiTheme;
import me.xpyex.software.feedback.util.LogUtil;
import me.xpyex.software.feedback.util.NetworkUtil;
import me.xpyex.software.feedback.util.TaskExecutor;
import me.xpyex.software.feedback.util.TimeUtil;

/**
 * 主窗口：顶部操作按钮 + 中间学生列表(不再分组)，日志统一输出到控制台。
 * <p>
 * 每行代表一名学生：勾选框 | 学生姓名 | 年级 | 剩余课次(≤5 红字加粗) | 课时安排 | 学案设置 | 反馈相关 | AI学情 | 上次反馈至今(次)
 */
public class MainWindow extends JFrame {
    // 空值(无课时配置 / 无历史反馈)始终排最后，不随升降序反转
    private static final Comparator<Integer> INT_ASC = Comparator.nullsLast(Integer::compareTo);
    private static final Comparator<Integer> INT_DESC = Comparator.nullsLast(Comparator.reverseOrder());

    // ==================== 排序器 ====================
    private static final Comparator<StudentInfo> BY_NAME_ASC =
        Comparator.comparing(StudentInfo::getRealName, Comparator.nullsLast(String::compareTo));
    private static final Comparator<StudentInfo> BY_NAME_DESC =
        Comparator.comparing(StudentInfo::getRealName, Comparator.nullsLast(Comparator.reverseOrder()));
    /**
     * 学生ID -> 指标结果；地图中不存在的学生表示仍在后台计算中(界面显示占位符)
     */
    private static final Map<Integer, StudentMetrics> metrics = new ConcurrentHashMap<>();
    private static final Comparator<StudentInfo> BY_REMAINING_ASC =
        Comparator.comparing(MainWindow::remainingKey, INT_ASC)
            .thenComparing(StudentReader.DISPLAY_ORDER);
    private static final Comparator<StudentInfo> BY_REMAINING_DESC =
        Comparator.comparing(MainWindow::remainingKey, INT_DESC)
            .thenComparing(StudentReader.DISPLAY_ORDER);
    private static final Comparator<StudentInfo> BY_FEEDBACK_ASC =
        Comparator.comparing(MainWindow::feedbackKey, INT_ASC)
            .thenComparing(StudentReader.DISPLAY_ORDER);
    private static final Comparator<StudentInfo> BY_FEEDBACK_DESC =
        Comparator.comparing(MainWindow::feedbackKey, INT_DESC)
            .thenComparing(StudentReader.DISPLAY_ORDER);
    /**
     * 每一轮「读取学生」的代数：旧一轮的后台结果回来时代数对不上就丢弃
     */
    private static final AtomicLong metricsGeneration = new AtomicLong();

    // ==================== 后台指标(剩余课次 / 上次反馈至今) ====================
    /**
     * 指标计算中的占位文本
     */
    private static final String METRIC_COMPUTING = "...";
    public static MainWindow current;
    private static Comparator<StudentInfo> studentOrder = StudentReader.DISPLAY_ORDER;  // 排序
    private final Set<Integer> selectedIds = new LinkedHashSet<>();
    /**
     * 学生列表容器(单一视图，不再按时段分组)
     */
    private final JPanel listContainer = new JPanel(new BorderLayout());
    /**
     * 两个指标列的 JLabel 引用(EDT 专用)，后台算完逐行回填，不必重建整个列表
     */
    private final Map<Integer, JLabel> remainingLabels = new HashMap<>();
    private final Map<Integer, JLabel> feedbackLabels = new HashMap<>();
    /**
     * 当前列表滚动面板，refreshAll 重建时用来恢复滚动位置
     */
    private JScrollPane currentScroll;
    private JLabel statusLabel;
    private JButton btnGetToken;
    private JButton btnReadStudents;
    private JButton btnPrintStudy;
    private JButton btnFeedback;
    private JButton btnBatchTaskSheet;
    private JButton btnStop;
    private JButton btnSettings;

    public MainWindow() {
        initUI();
    }

    private static boolean isMetricSorted() {
        return studentOrder == BY_REMAINING_ASC || studentOrder == BY_REMAINING_DESC
                   || studentOrder == BY_FEEDBACK_ASC || studentOrder == BY_FEEDBACK_DESC;
    }

    /**
     * 取某个指标值作为排序键：未算完 / 获取失败(-999) / 无配置(缺值) 都返回 null(排最后)
     */
    private static Integer metricKey(StudentInfo student, Function<StudentMetrics, Integer> getter) {
        StudentMetrics m = metrics.get(student.getStudentId());
        if (m == null) return null;
        Integer value = getter.apply(m);
        return value == null || value == ScheduleManager.COUNT_FAILED ? null : value;
    }

    /**
     * 剩余课次排序键
     */
    private static Integer remainingKey(StudentInfo student) {
        return metricKey(student, StudentMetrics::remaining);
    }

    /**
     * 上次反馈至今上课次数排序键
     */
    private static Integer feedbackKey(StudentInfo student) {
        return metricKey(student, StudentMetrics::feedbackWeeks);
    }

    /**
     * 显示主窗口
     */
    public static void showMainWindow() {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception e) {
                e.printStackTrace();
            }
            MainWindow window = new MainWindow();
            window.setVisible(true);
            window.refreshAll();
            current = window;
        });
    }

    private static JButton button(String text, String tip) {
        JButton b = new JButton(text);
        b.setFont(UiTheme.plain(13));
        b.setPreferredSize(new Dimension(118, 34));
        b.setToolTipText(tip);
        return b;
    }

    private static JLabel headerLabel(String text) {
        JLabel l = new JLabel(text, JLabel.CENTER);
        l.setFont(UiTheme.bold(13));
        l.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        return l;
    }

    // ==================== 顶部按钮栏 ====================

    private static JLabel cellLabel(String text) {
        JLabel l = new JLabel(text == null ? "" : text, JLabel.CENTER);
        l.setFont(UiTheme.plain(13));
        return l;
    }

    /**
     * 后台计算单个学生的指标(含网络请求，勿在 EDT 调用)
     */
    private static StudentMetrics computeMetrics(StudentInfo student) {
        int studentId = student.getStudentId();

        Integer remaining = null;
        StudentSchedule schedule = ScheduleManager.load(studentId);
        if (schedule != null) {
            remaining = ScheduleManager.remainingLessons(schedule);
        }

        Integer feedbackDays = null;
        Integer feedbackWeeks = null;
        List<StudentFeedbackHistory.Record> recent = FeedbackHistoryManager.recent(studentId, 1);
        if (recent != null && !recent.isEmpty()) {
            LocalDate lastDay = TimeUtil.parseIso(recent.get(0).getDate());
            if (lastDay != null) {
                int day = ScheduleManager.getStudyDaysAfterDate(studentId, lastDay, false);

                WeekFields wf = WeekFields.ISO; // 周一为一周起点
                int weeksBetween = Math.toIntExact(ChronoUnit.WEEKS.between(
                    lastDay.with(wf.dayOfWeek(), 1),   // 各自所在周的周一
                    LocalDate.now().with(wf.dayOfWeek(), 1)
                ) - 1);
                feedbackDays = day;
                feedbackWeeks = weeksBetween;
            }
        }
        return new StudentMetrics(remaining, feedbackDays, feedbackWeeks);
    }

    /**
     * 两个指标单元格共有的状态绘制：计算中占位 / 无数据(缺值) / 获取失败
     *
     * @return true 表示已处理完，调用方无需再绘制具体值
     */
    private static boolean paintMetricState(JLabel label, StudentMetrics m, String emptyText,
                                            Function<StudentMetrics, Integer> getter) {
        if (label == null) return true;
        resetMetricLabel(label);
        if (m == null) {
            label.setText(METRIC_COMPUTING);
            label.setForeground(UiTheme.MUTED);
            return true;
        }
        Integer value = getter.apply(m);
        if (value == null) {
            label.setText(emptyText);
            return true;
        }
        if (value == ScheduleManager.COUNT_FAILED) {  // 网络/鉴权失败/被中断
            label.setText("获取失败");
            label.setForeground(UiTheme.DANGER);
            return true;
        }
        return false;
    }

    /**
     * 剩余课次单元格：未算完显示占位符；无课时配置显示 —；≤5 红色加粗
     */
    private static void paintRemaining(JLabel label, StudentMetrics m) {
        if (paintMetricState(label, m, "—", StudentMetrics::remaining)) return;
        int remaining = m.remaining();
        label.setText(String.valueOf(remaining));
        if (remaining <= 5) {
            label.setFont(UiTheme.bold(13));
            label.setForeground(UiTheme.DANGER);
        }
    }

    /**
     * 上次反馈至今单元格：未算完显示占位符；无历史反馈显示 ——
     */
    private static void paintFeedback(JLabel label, StudentMetrics m) {
        if (paintMetricState(label, m, "——", StudentMetrics::feedbackDays)) return;
        label.setText(m.feedbackDays() + "次(" + m.feedbackWeeks() + "周)");
    }

    private static void resetMetricLabel(JLabel label) {
        label.setFont(UiTheme.plain(13));
        Color fg = UIManager.getColor("Label.foreground");
        label.setForeground(fg == null ? Color.BLACK : fg);
    }

    // ==================== 学生表格 ====================

    /**
     * 该轮后台计算是否已过期(新一轮读取学生开始 / 任务被停止)
     */
    private static boolean isMetricsStale(long generation) {
        return generation != metricsGeneration.get() || Thread.currentThread().isInterrupted();
    }

    private void initUI() {
        setTitle("爱优读学生反馈系统");
        setSize(1180, 760);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);

        JPanel mainPanel = new JPanel(new BorderLayout(8, 8));
        mainPanel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        mainPanel.add(createTopBar(), BorderLayout.NORTH);

        mainPanel.add(listContainer, BorderLayout.CENTER);

        statusLabel = new JLabel("就绪");
        statusLabel.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        mainPanel.add(statusLabel, BorderLayout.SOUTH);

        add(mainPanel);

        // 窗口关闭时清理资源
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent windowEvent) {
                TaskExecutor.stopCurrentTask();
                NetworkUtil.killEdgeDriver();
            }
        });
    }

    private JPanel createTopBar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        btnGetToken = button("获取token", "启动浏览器并登录以获取 Token");
        btnReadStudents = button("读取学生", "读取学生信息并刷新下方表格");
        btnPrintStudy = button("批量打印学案", "对勾选学生按学案设置批量打印");
        btnFeedback = button("批量生成反馈", "采集档案 / AI 生成反馈");
        btnBatchTaskSheet = button("批量生成AI任务单", "对表格中勾选的学生批量生成 AI 任务单");
        btnStop = button("停止任务", "立即停止当前正在运行的任务");
        btnStop.setBackground(new Color(255, 100, 100));
        btnSettings = button("偏好设置", "设置生成反馈时合并最近几条历史反馈");

        bar.add(btnGetToken);
        bar.add(btnReadStudents);
        bar.add(btnPrintStudy);
        bar.add(btnFeedback);
        bar.add(btnBatchTaskSheet);
        bar.add(btnStop);
        bar.add(btnSettings);

        bindActions();

        // 让任务运行期间自动禁用顶部按钮并更新状态栏
        TaskExecutor.initGUI(this, statusLabel, btnGetToken, btnReadStudents, btnPrintStudy,
            btnFeedback, btnBatchTaskSheet, btnSettings);
        return bar;
    }

    private void bindActions() {
        btnGetToken.addActionListener(e -> TaskExecutor.executeTask(() -> {
            log("正在启动浏览器，请在浏览器中完成登录...");
            TimeUtil.sleep(2000);
            TokenGetter.start();
        }, "TokenGetter-Thread"));

        btnReadStudents.addActionListener(e -> TaskExecutor.executeTask(() -> {
            long generation = metricsGeneration.incrementAndGet();
            metrics.clear();
            StudentReader.start();
            // 学生信息已就绪：立即渲染列表(课时/上次反馈先显示占位符)
            SwingUtilities.invokeLater(() -> {
                refreshAll();
                if (StudentReader.hasStudents()) {
                    TaskExecutor.updateStatus("正在计算课时与上次反馈…");
                }
            });
            // 课时与上次反馈涉及网络请求，放到后台逐个计算并逐行回填
            for (StudentInfo student : StudentReader.copyStudents().values()) {
                if (isMetricsStale(generation)) return;
                StudentMetrics m = computeMetrics(student);
                if (!publishStudentMetrics(student.getStudentId(), m, generation, false)) return;
            }
            SwingUtilities.invokeLater(() -> finishMetrics(generation));
        }, "StudentReader-Thread"));

        btnPrintStudy.addActionListener(e -> {
            if (!ensureStudents()) return;
            List<StudentInfo> selected = getSelectedStudents();
            if (selected.isEmpty()) {
                JOptionPane.showMessageDialog(this, "请先在表格中勾选学生！", "提示", JOptionPane.WARNING_MESSAGE);
                return;
            }
            TaskExecutor.executeTask(() -> PrintStudentStudy.startWithStudents(selected), "PrintStudentStudy-Thread");
        });

        btnFeedback.addActionListener(e -> {
            if (!ensureStudents()) return;
            int choice = JOptionPane.showOptionDialog(this,
                "请选择要执行的操作：", "批量生成反馈",
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null,
                new Object[]{"采集档案(生成 AI 素材)", "AI 反馈"}, null);
            if (choice == 0) {
                openCollectDialog();
            } else if (choice == 1) {
                openAiFeedbackDialog();
            }
        });

        btnBatchTaskSheet.addActionListener(e -> {
            if (!ensureStudents()) return;
            List<StudentInfo> selected = getSelectedStudents();
            if (selected.isEmpty()) {
                JOptionPane.showMessageDialog(this, "请先在表格中勾选学生！", "提示", JOptionPane.WARNING_MESSAGE);
                return;
            }
            int lessonCount = TaskSheetGenerator.getLessonCount();
            int examCount = TaskSheetGenerator.getExamCount();
            TaskExecutor.executeTask(() -> {
                List<String> results = new ArrayList<>();
                int total = selected.size();
                int current = 0;
                for (StudentInfo student : selected) {
                    if (Thread.currentThread().isInterrupted()) {
                        log("批量生成AI任务单已中断");
                        break;
                    }
                    current++;
                    TaskExecutor.updateStatus("批量生成AI任务单 " + current + "/" + total + "：" + student.getRealName());
                    try {
                        results.add(TaskSheetGenerator.generate(student, lessonCount, examCount));
                    } catch (Exception ex) {
                        LogUtil.logNecessary("✗ 生成 " + student.getRealName() + " 的 AI 任务单失败：" + ex.getMessage());
                    }
                }
                String joined = String.join("\n\n", results);
                SwingUtilities.invokeLater(() -> {
                    if (joined.isBlank()) {
                        JOptionPane.showMessageDialog(this, "未能生成任何 AI 任务单，请查看控制台日志",
                            "提示", JOptionPane.WARNING_MESSAGE);
                        return;
                    }
                    log("批量生成AI任务单完成，共 " + results.size() + " 份");
                    AiStudyDialog.showResultDialog(this, "批量AI任务单", joined);
                });
            }, "BatchTaskSheet-Thread");
        });

        btnStop.addActionListener(e -> TaskExecutor.stopCurrentTask());
        btnSettings.addActionListener(e -> SettingsDialog.showDialog(this));
    }

    private boolean ensureStudents() {
        if (StudentReader.hasStudents()) return true;
        JOptionPane.showMessageDialog(this, "请先执行【读取学生】操作！", "提示", JOptionPane.WARNING_MESSAGE);
        return false;
    }

    /**
     * 采集档案：选择学生与日期范围
     */
    private void openCollectDialog() {
        StudentProfileDialog.showDialog(this, (students, dateRangeMap) -> {
            if (students.isEmpty()) return;
            StudentInfoCollector.setSelectedStudents(students);
            // 使用同一日期范围(批量选择时通常一致)
            if (!dateRangeMap.isEmpty()) {
                String[] range = dateRangeMap.values().iterator().next();
                StudentInfoCollector.setStart(range[0]);
                StudentInfoCollector.setEnd(range[1]);
            }
            TaskExecutor.executeTask(StudentInfoCollector::start, "StudentInfoCollector-Thread");
        });
    }

    /**
     * AI 反馈：选择学生
     */
    private void openAiFeedbackDialog() {
        SimpleStudentSelectionDialog.showDialog(this, "AI 反馈", selected ->
                                                                     TaskExecutor.executeTask(() -> DeepSeekAnalyzer.startWithStudents(selected), "DeepSeekAnalyzer-Thread"));
    }

    /**
     * 刷新中部区域：重建学生列表(单一视图，不再分组)。必须在 EDT 上调用。
     */
    public void refreshAll() {
        Map<Integer, StudentInfo> students = StudentReader.copyStudents();
        int oldScroll = currentScroll == null ? 0 : currentScroll.getVerticalScrollBar().getValue();

        listContainer.removeAll();
        selectedIds.retainAll(students.keySet());
        remainingLabels.clear();
        feedbackLabels.clear();

        if (students.isEmpty()) {
            currentScroll = null;
            JLabel empty = new JLabel("暂无学生数据，请点击顶部【读取学生】加载", JLabel.CENTER);
            empty.setFont(UiTheme.plain(15));
            empty.setForeground(Color.GRAY);
            JPanel p = new JPanel(new BorderLayout());
            p.add(empty, BorderLayout.CENTER);
            listContainer.add(p, BorderLayout.CENTER);
        } else {
            List<StudentInfo> all = students.values().stream()
                                        .sorted(studentOrder == null ? StudentReader.DISPLAY_ORDER : studentOrder)
                                        .toList();
            listContainer.add(buildStudentList(all), BorderLayout.CENTER);
        }
        listContainer.revalidate();
        listContainer.repaint();
        restoreScroll(oldScroll);
        updateStatusLabel();
    }

    /**
     * 重建列表后恢复之前的滚动位置(等布局完成后再设置)
     */
    private void restoreScroll(int value) {
        if (value <= 0 || currentScroll == null) return;
        SwingUtilities.invokeLater(() -> {
            if (currentScroll == null) return;
            JScrollBar bar = currentScroll.getVerticalScrollBar();
            int max = Math.max(0, bar.getMaximum() - bar.getVisibleAmount());
            bar.setValue(Math.min(value, max));
        });
    }

    /**
     * 构建学生列表：表头(含全选) + 可滚动学生行
     */
    private JPanel buildStudentList(List<StudentInfo> students) {
        JPanel content = new JPanel(new BorderLayout());

        List<JCheckBox> rowBoxes = new ArrayList<>();
        JPanel rowsPanel = new JPanel();
        rowsPanel.setLayout(new BoxLayout(rowsPanel, BoxLayout.Y_AXIS));
        for (StudentInfo student : students) {
            rowsPanel.add(buildStudentRow(student, rowBoxes));
        }

        content.add(buildHeader(rowBoxes), BorderLayout.NORTH);

        JScrollPane scroll = new JScrollPane(rowsPanel);
        scroll.getVerticalScrollBar().setUnitIncrement(20);
        currentScroll = scroll;
        content.add(scroll, BorderLayout.CENTER);
        return content;
    }

    // ==================== 后台指标计算与回填 ====================

    /**
     * 表头行(列宽与数据行保持一致：9 列 GridLayout)
     */
    private JPanel buildHeader(List<JCheckBox> rowBoxes) {
        JPanel header = new JPanel(new GridLayout(1, 9, 2, 0));
        header.setBorder(BorderFactory.createMatteBorder(0, 0, 2, 0, Color.DARK_GRAY));

        JCheckBox selectAll = new JCheckBox("全选");
        selectAll.setHorizontalAlignment(JCheckBox.CENTER);
        selectAll.addActionListener(e -> {
            for (JCheckBox cb : rowBoxes) {
                cb.setSelected(selectAll.isSelected());
            }
            updateStatusLabel();
        });

        header.add(selectAll);
        header.add(sortableHeader("学生姓名", BY_NAME_ASC, BY_NAME_DESC));
        header.add(defaultOrderHeader());
        header.add(sortableHeader("剩余课次", BY_REMAINING_ASC, BY_REMAINING_DESC));
        header.add(headerLabel("课时安排"));
        header.add(headerLabel("学案设置"));
        header.add(headerLabel("AI学情"));
        header.add(headerLabel("反馈相关"));
        header.add(sortableHeader("上次反馈至今(次)", BY_FEEDBACK_ASC, BY_FEEDBACK_DESC));
        return header;
    }

    /**
     * 可点击表头：统一设置手型光标 / 提示，点击后执行动作并刷新列表
     */
    private JLabel clickableHeader(String text, String tip, Runnable onClick) {
        JLabel l = headerLabel(text);
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.setToolTipText(tip);
        l.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                onClick.run();
                refreshAll();
            }
        });
        return l;
    }

    /**
     * 可点击排序表头：点击在正序 / 倒序之间切换，当前方向以 ▲ / ▼ 标示
     */
    private JLabel sortableHeader(String base, Comparator<StudentInfo> asc, Comparator<StudentInfo> desc) {
        String suffix = studentOrder == asc ? " ▲" : studentOrder == desc ? " ▼" : "";
        return clickableHeader(base + suffix, "点击按「" + base + "」正序 / 倒序排序",
            () -> studentOrder = (studentOrder == asc) ? desc : asc);
    }

    /**
     * 年级表头：点击恢复默认排序(年级为主 + 姓名为辅)
     */
    private JLabel defaultOrderHeader() {
        return clickableHeader("年级", "点击恢复默认排序(年级为主 + 姓名为辅)",
            () -> studentOrder = StudentReader.DISPLAY_ORDER);
    }

    /**
     * 单行：勾选框 | 姓名 | 年级 | 剩余课次 | 课时安排 | 学案设置 | 反馈相关 | AI学情 | 上次反馈至今
     */
    private JPanel buildStudentRow(StudentInfo student, List<JCheckBox> rowBoxes) {
        JPanel row = new JPanel(new GridLayout(1, 9, 2, 0));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        row.setPreferredSize(new Dimension(600, 40));
        row.setBorder(BorderFactory.createEmptyBorder(1, 2, 1, 2));

        int studentId = student.getStudentId();

        // 第0列 勾选框
        JCheckBox cb = new JCheckBox("", selectedIds.contains(studentId));
        cb.setHorizontalAlignment(JCheckBox.CENTER);
        cb.addItemListener(e -> {
            if (cb.isSelected()) {
                selectedIds.add(studentId);
            } else {
                selectedIds.remove(studentId);
            }
            updateStatusLabel();
        });
        rowBoxes.add(cb);
        row.add(cb);

        // 第1列 姓名
        row.add(cellLabel(student.getRealName()));

        // 第2列 年级
        row.add(cellLabel(student.getGradeValue()));

        // 第3列 剩余课次(≤5 红字加粗)
        JLabel remaining = cellLabel("");
        remainingLabels.put(studentId, remaining);
        paintRemaining(remaining, metrics.get(studentId));
        row.add(remaining);

        // 第4-7列 操作按钮
        JButton btnSchedule = new JButton("课时安排");
        JButton btnStudy = new JButton("学案设置");
        JButton btnAiStudy = new JButton("AI学情");
        JButton btnFeedback = new JButton("反馈相关");
        for (JButton b : new JButton[]{btnSchedule, btnStudy, btnAiStudy, btnFeedback}) {
            b.setFont(UiTheme.plain(12));
            row.add(b);
        }

        // 第8列 上次反馈至今
        JLabel countsAfterLastFeedback = cellLabel("");
        feedbackLabels.put(studentId, countsAfterLastFeedback);
        paintFeedback(countsAfterLastFeedback, metrics.get(studentId));
        row.add(countsAfterLastFeedback);

        btnSchedule.addActionListener(e -> {
            ScheduleDialog.showDialog(this, student);
            recalcStudentMetricsAsync(student); // 课时变化会改变剩余课次
        });
        btnStudy.addActionListener(e -> StudyConfigDialog.showDialog(this, student));
        btnFeedback.addActionListener(e -> {
            StudentActionDialog.showDialog(this, student);
            recalcStudentMetricsAsync(student); // 弹窗内可能修改了历史反馈
        });
        btnAiStudy.addActionListener(e -> AiStudyDialog.showDialog(this, student));
        return row;
    }

    /**
     * EDT 上回填单个学生的两个指标单元格(逐行刷新，不重建列表)
     */
    private void applyStudentMetrics(int studentId, StudentMetrics m, long generation) {
        if (generation != metricsGeneration.get()) return;
        paintRemaining(remainingLabels.get(studentId), m);
        paintFeedback(feedbackLabels.get(studentId), m);
    }

    /**
     * 一轮后台计算结束：若当前按指标列排序，需按新值重排；否则标签已逐行回填
     */
    private void finishMetrics(long generation) {
        if (generation != metricsGeneration.get()) return;
        if (isMetricSorted()) {
            refreshAll();
        }
        log("课时与上次反馈计算完成");
    }

    /**
     * 后台线程：记录单个学生的指标结果并排队在 EDT 上回填。
     *
     * @param resortIfMetricSorted 当前按指标列排序时是否整表重排(批量计算由 finishMetrics 统一重排，传 false)
     * @return 若本轮已过期/被中断则返回 false，调用方应停止后续计算
     */
    private boolean publishStudentMetrics(int studentId, StudentMetrics m, long generation, boolean resortIfMetricSorted) {
        if (isMetricsStale(generation)) return false;
        metrics.put(studentId, m);
        SwingUtilities.invokeLater(() -> {
            if (generation != metricsGeneration.get()) return;
            applyStudentMetrics(studentId, m, generation);
            if (resortIfMetricSorted && isMetricSorted()) refreshAll();
        });
        return true;
    }

    /**
     * 重新计算单个学生的指标(对话框保存后调用)：保留旧值直到新值算完，再回填
     */
    private void recalcStudentMetricsAsync(StudentInfo student) {
        int studentId = student.getStudentId();
        long generation = metricsGeneration.get();
        Thread thread = new Thread(() -> {
            StudentMetrics m = computeMetrics(student);
            publishStudentMetrics(studentId, m, generation, true);
        }, "MetricsRefresh-" + studentId);
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * 勾选状态 -> 学生列表(按勾选顺序)
     */
    private List<StudentInfo> getSelectedStudents() {
        List<StudentInfo> list = new ArrayList<>();
        for (int id : selectedIds) {
            StudentInfo s = StudentReader.getStudentById(id);
            if (s != null) list.add(s);
        }
        return list;
    }

    private void updateStatusLabel() {
        int total = StudentReader.getStudentCount();
        statusLabel.setText(String.format("共读取 %d 名学生 · 已选择 %d", total, selectedIds.size()));
    }

    public void log(String message) {
        LogUtil.logNecessary(message);
    }

    // ==================== 控制台日志(兼容旧调用点，不再写入界面) ====================

    /**
     * 单行指标计算结果：remaining / feedbackDays 为 null 表示无课时配置 / 无历史反馈
     */
    private record StudentMetrics(Integer remaining, Integer feedbackDays, Integer feedbackWeeks) {
    }
}
