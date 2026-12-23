package me.xpyex.software.feedback.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import me.xpyex.software.feedback.data.ExamQuestionType;
import me.xpyex.software.feedback.data.StudentExamHistory;
import me.xpyex.software.feedback.data.StudentExamHistory.ExamRecord;
import me.xpyex.software.feedback.data.StudentExamHistory.Section;
import me.xpyex.software.feedback.exam.ExamHistoryManager;
import me.xpyex.software.feedback.packet.both.StudentInfo;
import me.xpyex.software.feedback.tasks.ai.TaskSheetGenerator;
import me.xpyex.software.feedback.ui.basic.UiTheme;
import me.xpyex.software.feedback.ui.basic.UiUtil;
import me.xpyex.software.feedback.util.LogUtil;
import me.xpyex.software.feedback.util.TaskExecutor;
import me.xpyex.software.feedback.util.TimeUtil;

/**
 * AI 学情弹窗(单名学生)，包含两个标签页：
 * <ul>
 *     <li>AI任务单：读取最近 n 次上课任务完成情况与最近 n 次考试情况，发送给 AI 生成任务单</li>
 *     <li>AI考情：录入/保存各次英语考试的各题型总题数、分值、答对数量，并计算正确率</li>
 * </ul>
 */
public class AiStudyDialog extends JDialog {
    private final StudentInfo student;

    // ==================== AI任务单 ====================
    private final JSpinner lessonSpinner;
    private final JSpinner examSpinner;
    private final JTextArea taskResultArea = new JTextArea(16, 60);
    private final JLabel taskStatusLabel = new JLabel(" ");

    // ==================== AI考情 ====================
    private final StudentExamHistory examHistory;
    private final DefaultListModel<ExamRecord> examListModel = new DefaultListModel<>();
    private final JList<ExamRecord> examList = new JList<>(examListModel);
    private final JTextField examDateField = new JTextField(11);
    private final JTextField examTitleField = new JTextField(24);
    private final Map<ExamQuestionType, SectionFields> sectionFields = new EnumMap<>(ExamQuestionType.class);
    private final JLabel readingAvgLabel = new JLabel();
    private ExamRecord editingRecord;

    private AiStudyDialog(JFrame parent, StudentInfo student) {
        super(parent, "AI学情 - " + student.getRealName(), true);
        this.student = student;
        this.lessonSpinner = new JSpinner(new SpinnerNumberModel(
            TaskSheetGenerator.getLessonCount(), 0, 50, 1));
        this.examSpinner = new JSpinner(new SpinnerNumberModel(
            TaskSheetGenerator.getExamCount(), 0, 50, 1));
        this.examHistory = ExamHistoryManager.loadOrEmpty(student);

        initUI();
        refreshExamList();
        loadExamIntoForm(null);
        pack();
        setSize(new Dimension(880, 740));
        setMinimumSize(new Dimension(760, 620));
        setLocationRelativeTo(parent);
    }

    public static void showDialog(JFrame parent, StudentInfo student) {
        new AiStudyDialog(parent, student).setVisible(true);
    }

    /**
     * 展示只读结果文本（支持一键复制），供单生/批量任务单使用
     */
    public static void showResultDialog(JFrame parent, String title, String content) {
        JDialog dialog = new JDialog(parent, title, true);
        JPanel main = new JPanel(new BorderLayout(8, 8));
        main.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        JTextArea area = new JTextArea(content, 20, 60);
        area.setFont(UiTheme.plain(13));
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        main.add(new JScrollPane(area), BorderLayout.CENTER);

        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        JButton copyBtn = new JButton("复制全部");
        JButton closeBtn = new JButton("关闭");
        copyBtn.addActionListener(e -> {
            area.selectAll();
            area.copy();
            area.setCaretPosition(0);
        });
        closeBtn.addActionListener(e -> dialog.dispose());
        bottom.add(copyBtn);
        bottom.add(closeBtn);
        main.add(bottom, BorderLayout.SOUTH);

        dialog.setContentPane(main);
        dialog.pack();
        dialog.setSize(new Dimension(880, 740));
        dialog.setLocationRelativeTo(parent);
        dialog.setVisible(true);
    }

    private static JTextField numericField(int columns) {
        JTextField field = new JTextField(columns);
        field.setFont(UiTheme.plain(13));
        field.setHorizontalAlignment(JTextField.CENTER);
        Dimension size = new Dimension(56, 26);
        field.setPreferredSize(size);
        field.setMinimumSize(size);
        return field;
    }

    private static String formatScore(double score) {
        if (score == Math.rint(score)) return String.valueOf((long) score);
        return String.valueOf(score);
    }

    // ==================== AI任务单 ====================

    /**
     * 空串按 0 处理；非法/负数返回 null
     */
    private static Integer parseNonNegativeInt(String text) {
        String trimmed = text == null ? "" : text.trim();
        if (trimmed.isEmpty()) return 0;
        try {
            int value = Integer.parseInt(trimmed);
            return value < 0 ? null : value;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 空串按 0 处理；非法/负数/非有限数返回 null
     */
    private static Double parseNonNegativeDouble(String text) {
        String trimmed = text == null ? "" : text.trim();
        if (trimmed.isEmpty()) return 0.0;
        try {
            double value = Double.parseDouble(trimmed);
            return value < 0 || !Double.isFinite(value) ? null : value;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void initUI() {
        JTabbedPane tabs = new JTabbedPane();
        tabs.setFont(UiTheme.plain(13));
        tabs.addTab("AI任务单", buildTaskPanel());
        tabs.addTab("AI考情", buildExamPanel());
        add(tabs);
    }

    // ==================== AI考情 ====================

    private JPanel buildTaskPanel() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        JPanel top = new JPanel(new BorderLayout(6, 6));

        JPanel configLine = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        configLine.add(new JLabel("读取前"));
        lessonSpinner.setPreferredSize(new Dimension(64, 28));
        configLine.add(lessonSpinner);
        configLine.add(new JLabel("次上课任务；最近"));
        examSpinner.setPreferredSize(new Dimension(64, 28));
        configLine.add(examSpinner);
        configLine.add(new JLabel("次考试情况"));
        top.add(configLine, BorderLayout.NORTH);

        JLabel hint = new JLabel("<html>将以上素材发送给 AI 生成任务单；提示词文件：AI/" + TaskSheetGenerator.PROMPT_FILE
                                     + "(可自行编写)。</html>");
        hint.setFont(UiTheme.plain(12));
        top.add(hint, BorderLayout.CENTER);
        panel.add(top, BorderLayout.NORTH);

        taskResultArea.setFont(UiTheme.plain(13));
        taskResultArea.setEditable(false);
        taskResultArea.setLineWrap(true);
        taskResultArea.setWrapStyleWord(true);
        JScrollPane scroll = new JScrollPane(taskResultArea);
        panel.add(scroll, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(8, 4));
        taskStatusLabel.setFont(UiTheme.plain(12));
        bottom.add(taskStatusLabel, BorderLayout.WEST);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        JButton copyBtn = new JButton("复制结果");
        JButton generateBtn = new JButton("生成AI任务单");
        copyBtn.addActionListener(e -> copyTaskResult());
        generateBtn.addActionListener(e -> generateTaskSheet(generateBtn));
        buttons.add(copyBtn);
        buttons.add(generateBtn);
        bottom.add(buttons, BorderLayout.EAST);
        panel.add(bottom, BorderLayout.SOUTH);

        lessonSpinner.addChangeListener(e ->
                                            TaskSheetGenerator.setLessonCount((Integer) lessonSpinner.getValue()));
        examSpinner.addChangeListener(e ->
                                          TaskSheetGenerator.setExamCount((Integer) examSpinner.getValue()));

        return panel;
    }

    private void generateTaskSheet(JButton generateBtn) {
        int lessonCount = (Integer) lessonSpinner.getValue();
        int examCount = (Integer) examSpinner.getValue();
        TaskSheetGenerator.setLessonCount(lessonCount);
        TaskSheetGenerator.setExamCount(examCount);

        taskResultArea.setText("");
        taskStatusLabel.setText("正在读取学情并请求 AI…");
        generateBtn.setEnabled(false);

        String error = TaskExecutor.executeTask(() -> {
            try {
                String answer = TaskSheetGenerator.generate(student, lessonCount, examCount);
                LogUtil.logNecessary("√ 已生成 AI 任务单：" + student.getRealName());
                SwingUtilities.invokeLater(() -> {
                    if (!isDisplayable()) return;
                    taskResultArea.setText(answer);
                    taskResultArea.setCaretPosition(0);
                    taskStatusLabel.setText("生成完成");
                    generateBtn.setEnabled(true);
                });
            } catch (Exception ex) {
                LogUtil.logNecessary("✗ 生成 AI 任务单失败：" + ex.getMessage());
                SwingUtilities.invokeLater(() -> {
                    if (!isDisplayable()) return;
                    taskStatusLabel.setText("生成失败");
                    generateBtn.setEnabled(true);
                    UiUtil.error(AiStudyDialog.this, "生成失败：" + ex.getMessage());
                });
            }
        }, "TaskSheet-Thread");
        if (error != null) {
            taskStatusLabel.setText("已有任务正在运行，请先停止当前任务");
            generateBtn.setEnabled(true);
        }
    }

    private void copyTaskResult() {
        String text = taskResultArea.getText();
        if (text == null || text.isBlank()) {
            UiUtil.warn(this, "暂无可复制的结果");
            return;
        }
        taskResultArea.selectAll();
        taskResultArea.copy();
        taskResultArea.setCaretPosition(0);
        taskStatusLabel.setText("已复制到剪贴板");
    }

    private JPanel buildExamPanel() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        // 已保存考试列表
        JPanel listPanel = new JPanel(new BorderLayout(6, 4));
        listPanel.setBorder(BorderFactory.createTitledBorder("已保存考试(按时间从近到远)"));

        examList.setFont(UiTheme.plain(12));
        examList.setVisibleRowCount(4);
        examList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value,
                                                          int index, boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof ExamRecord record) {
                    StringBuilder text = new StringBuilder();
                    text.append(record.getDate() == null ? "未知日期" : record.getDate())
                        .append("  ").append(Objects.toString(record.getTitle(), ""));
                    Double avg = record.readingAverageRate();
                    if (avg != null) {
                        text.append("  [阅读四篇平均 ").append(StudentExamHistory.formatRate(avg)).append("]");
                    }
                    setText(text.toString());
                    setFont(UiTheme.plain(12));
                }
                return this;
            }
        });
        examList.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            ExamRecord selected = examList.getSelectedValue();
            if (selected != null) loadExamIntoForm(selected);
        });
        JScrollPane listScroll = new JScrollPane(examList);
        listScroll.setPreferredSize(new Dimension(620, 100));
        listPanel.add(listScroll, BorderLayout.CENTER);

        JPanel listOps = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        JButton newBtn = new JButton("新建考试");
        JButton deleteBtn = new JButton("删除所选");
        listOps.add(newBtn);
        listOps.add(deleteBtn);
        listPanel.add(listOps, BorderLayout.SOUTH);
        panel.add(listPanel, BorderLayout.NORTH);

        // 编辑区
        JPanel editor = new JPanel(new BorderLayout(6, 6));
        editor.setBorder(BorderFactory.createTitledBorder("填写 / 编辑考试"));

        JPanel meta = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        meta.add(new JLabel("考试日期："));
        examDateField.setFont(UiTheme.plain(13));
        examDateField.setToolTipText("yyyy-MM-dd");
        meta.add(examDateField);
        meta.add(new JLabel("考试标题："));
        examTitleField.setFont(UiTheme.plain(13));
        meta.add(examTitleField);
        editor.add(meta, BorderLayout.NORTH);

        JPanel grid = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(3, 6, 3, 6);
        gbc.fill = GridBagConstraints.NONE;
        gbc.anchor = GridBagConstraints.CENTER;

        String[] headers = {"题型", "总题数", "本题型总分", "答对数量", "正确率"};
        for (int i = 0; i < headers.length; i++) {
            gbc.gridx = i;
            gbc.gridy = 0;
            gbc.weightx = i == 0 ? 1.0 : 0;
            gbc.anchor = i == 0 ? GridBagConstraints.WEST : GridBagConstraints.CENTER;
            JLabel h = new JLabel(headers[i]);
            h.setFont(UiTheme.bold(13));
            grid.add(h, gbc);
        }

        int row = 1;
        for (ExamQuestionType type : ExamQuestionType.values()) {
            SectionFields fields = buildSectionRow(type, grid, gbc, row++);
            sectionFields.put(type, fields);
        }

        JScrollPane gridScroll = new JScrollPane(grid);
        gridScroll.getVerticalScrollBar().setUnitIncrement(16);
        editor.add(gridScroll, BorderLayout.CENTER);
        panel.add(editor, BorderLayout.CENTER);

        // 底部：阅读四篇平均正确率 + 保存/关闭
        JPanel bottom = new JPanel(new BorderLayout(8, 4));
        readingAvgLabel.setFont(UiTheme.bold(13));
        readingAvgLabel.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        bottom.add(readingAvgLabel, BorderLayout.WEST);

        JPanel bottomBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        JButton saveBtn = new JButton("保存考试");
        JButton closeBtn = new JButton("关闭");
        saveBtn.addActionListener(e -> saveExam());
        closeBtn.addActionListener(e -> dispose());
        bottomBtns.add(saveBtn);
        bottomBtns.add(closeBtn);
        bottom.add(bottomBtns, BorderLayout.EAST);
        panel.add(bottom, BorderLayout.SOUTH);

        newBtn.addActionListener(e -> {
            examList.clearSelection();
            loadExamIntoForm(null);
        });
        deleteBtn.addActionListener(e -> deleteSelectedExam());

        return panel;
    }

    private SectionFields buildSectionRow(ExamQuestionType type, JPanel grid,
                                          GridBagConstraints gbc, int row) {
        gbc.gridy = row;

        gbc.gridx = 0;
        gbc.weightx = 1.0;
        gbc.anchor = GridBagConstraints.WEST;
        JLabel typeLabel = new JLabel(type.getName());
        typeLabel.setFont(UiTheme.plain(13));
        grid.add(typeLabel, gbc);

        JTextField total = numericField(4);
        JTextField score = numericField(4);
        JTextField correct = numericField(4);
        score.setToolTipText("本题型总分(满分)；作文/读后续写可只填此项");
        total.setToolTipText("总题数");
        correct.setToolTipText("答对数量");

        JLabel rate = new JLabel("—");
        rate.setFont(UiTheme.plain(13));
        rate.setPreferredSize(new Dimension(60, 26));
        rate.setHorizontalAlignment(JLabel.CENTER);

        gbc.weightx = 0;
        gbc.anchor = GridBagConstraints.CENTER;
        gbc.gridx = 1;
        grid.add(total, gbc);
        gbc.gridx = 2;
        grid.add(score, gbc);
        gbc.gridx = 3;
        grid.add(correct, gbc);
        gbc.gridx = 4;
        grid.add(rate, gbc);

        UiUtil.onDocumentChange(total.getDocument(), this::updateRates);
        UiUtil.onDocumentChange(score.getDocument(), this::updateRates);
        UiUtil.onDocumentChange(correct.getDocument(), this::updateRates);
        return new SectionFields(total, score, correct, rate);
    }

    /**
     * 实时刷新各题型正确率与阅读四篇平均正确率(仅在输入合法时显示数值)
     */
    private void updateRates() {
        double readingSum = 0;
        int readingCount = 0;

        for (Map.Entry<ExamQuestionType, SectionFields> entry : sectionFields.entrySet()) {
            ExamQuestionType type = entry.getKey();
            SectionFields f = entry.getValue();

            Integer total = parseNonNegativeInt(f.total().getText());
            Integer correct = parseNonNegativeInt(f.correct().getText());
            boolean valid = total != null && correct != null && total > 0 && correct <= total;
            if (valid) {
                double rate = correct / (double) total;
                f.rate().setText(StudentExamHistory.formatRate(rate));
                if (type.isReading()) {
                    readingSum += rate;
                    readingCount++;
                }
            } else {
                f.rate().setText("—");
            }
        }

        if (readingCount == 0) {
            readingAvgLabel.setText("阅读四篇平均正确率：—");
        } else {
            String suffix = readingCount < 4 ? "(已填 " + readingCount + " 篇)" : "";
            readingAvgLabel.setText("阅读四篇平均正确率："
                                        + StudentExamHistory.formatRate(readingSum / readingCount) + suffix);
        }
    }

    private void refreshExamList() {
        ExamHistoryManager.sortNewestFirst(examHistory.getExams());
        examListModel.clear();
        for (ExamRecord record : examHistory.getExams()) {
            examListModel.addElement(record);
        }
    }

    /**
     * 把记录载入编辑区；record 为 null 表示新建空白表单(日期默认今天)
     */
    private void loadExamIntoForm(ExamRecord record) {
        editingRecord = record;
        if (record == null) {
            examDateField.setText(TimeUtil.toIso(LocalDate.now()));
            examTitleField.setText("");
            for (SectionFields f : sectionFields.values()) {
                f.total().setText("");
                f.score().setText("");
                f.correct().setText("");
            }
        } else {
            examDateField.setText(record.getDate() == null ? "" : record.getDate());
            examTitleField.setText(record.getTitle() == null ? "" : record.getTitle());
            for (Map.Entry<ExamQuestionType, SectionFields> entry : sectionFields.entrySet()) {
                Section section = record.sectionOf(entry.getKey());
                SectionFields f = entry.getValue();
                if (section == null) {
                    f.total().setText("");
                    f.score().setText("");
                    f.correct().setText("");
                } else {
                    f.total().setText(section.getTotal() > 0 ? String.valueOf(section.getTotal()) : "");
                    f.score().setText(section.getScore() > 0 ? formatScore(section.getScore()) : "");
                    f.correct().setText(section.getTotal() > 0 ? String.valueOf(section.getCorrect()) : "");
                }
            }
        }
        updateRates();
    }

    private void saveExam() {
        LocalDate date = TimeUtil.parseIso(examDateField.getText().trim());
        if (date == null) {
            UiUtil.error(this, "考试日期格式错误！请使用 yyyy-MM-dd");
            return;
        }
        String title = examTitleField.getText().trim();
        if (title.isEmpty()) {
            UiUtil.warn(this, "考试标题不能为空！");
            return;
        }

        Map<String, Section> sections = new LinkedHashMap<>();
        for (Map.Entry<ExamQuestionType, SectionFields> entry : sectionFields.entrySet()) {
            ExamQuestionType type = entry.getKey();
            SectionFields f = entry.getValue();
            Integer total = parseNonNegativeInt(f.total().getText());
            Double score = parseNonNegativeDouble(f.score().getText());
            Integer correct = parseNonNegativeInt(f.correct().getText());
            if (total == null) {
                UiUtil.error(this, "题型「" + type.getName() + "」的总题数输入非法！");
                return;
            }
            if (score == null) {
                UiUtil.error(this, "题型「" + type.getName() + "」的本题型总分输入非法！");
                return;
            }
            if (correct == null) {
                UiUtil.error(this, "题型「" + type.getName() + "」的答对数量输入非法！");
                return;
            }
            if (correct > total) {
                UiUtil.error(this, "题型「" + type.getName() + "」的答对数量不能大于总题数！");
                return;
            }
            if (total > 0 || score > 0 || correct > 0) {
                sections.put(type.getName(), Section.of()
                                                 .setTotal(total)
                                                 .setScore(score)
                                                 .setCorrect(correct));
            }
        }

        ExamRecord record = ExamRecord.of()
                                .setDate(TimeUtil.toIso(date))
                                .setTitle(title)
                                .setSections(sections);
        ExamRecord previous = editingRecord;
        if (previous != null) {
            ExamHistoryManager.removeByIdentity(examHistory.getExams(), previous);
        }
        examHistory.getExams().add(record);
        if (!ExamHistoryManager.save(student, examHistory)) {
            // 保存失败则回滚内存中的修改
            ExamHistoryManager.removeByIdentity(examHistory.getExams(), record);
            if (previous != null) examHistory.getExams().add(previous);
            ExamHistoryManager.sortNewestFirst(examHistory.getExams());
            refreshExamList();
            UiUtil.error(this, "保存考试记录失败，请查看控制台");
            return;
        }

        LogUtil.logNecessary("√ 已保存考试记录：" + student.getRealName() + " "
                                 + ExamHistoryManager.describe(record));
        refreshExamList();
        int idx = ExamHistoryManager.indexOfIdentity(examHistory.getExams(), record);
        if (idx >= 0) {
            examList.setSelectedIndex(idx); // 触发 loadExamIntoForm(record)
        } else {
            loadExamIntoForm(record);
        }
    }

    private void deleteSelectedExam() {
        ExamRecord selected = examList.getSelectedValue();
        if (selected == null) {
            UiUtil.warn(this, "请先在列表中选择要删除的考试记录");
            return;
        }
        int option = JOptionPane.showConfirmDialog(this,
            "确定删除考试记录「" + ExamHistoryManager.describe(selected) + "」吗？",
            "删除考试", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (option != JOptionPane.OK_OPTION) return;

        if (ExamHistoryManager.removeByIdentity(examHistory.getExams(), selected)
                && ExamHistoryManager.save(student, examHistory)) {
            LogUtil.logNecessary("已删除考试记录：" + student.getRealName() + " "
                                     + ExamHistoryManager.describe(selected));
            refreshExamList();
            loadExamIntoForm(null);
        } else {
            UiUtil.error(this, "删除失败，请查看控制台");
        }
    }

    private record SectionFields(JTextField total, JTextField score, JTextField correct, JLabel rate) {
    }
}
