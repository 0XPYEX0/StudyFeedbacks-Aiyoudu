package me.xpyex.software.feedback.ui;

import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import me.xpyex.software.feedback.packet.both.StudentInfo;
import me.xpyex.software.feedback.ui.basic.BaseStudentSelectionDialog;
import me.xpyex.software.feedback.ui.basic.UiTheme;
import me.xpyex.software.feedback.ui.basic.UiUtil;
import me.xpyex.software.feedback.util.TimeUtil;

/**
 * 学生档案采集选择对话框
 * 布局：左边勾选框 + 中间学生信息 + 右边日期选择
 */
public class StudentProfileDialog extends BaseStudentSelectionDialog {
    private final Map<Integer, JTextField> startDateFields = new HashMap<>();  // 学生ID -> 开始日期
    private final Map<Integer, JTextField> endDateFields = new HashMap<>();    // 学生ID -> 结束日期
    private ProfileCallback callback;

    private StudentProfileDialog(JFrame parent, ProfileCallback callback) {
        super(parent, "采集档案");
        this.callback = callback;
        setSize(700, 600);
        initBaseUI();
    }

    /**
     * 显示学生档案采集对话框
     */
    public static void showDialog(JFrame parent, ProfileCallback callback) {
        StudentProfileDialog dialog = new StudentProfileDialog(parent, callback);
        dialog.setVisible(true);
    }

    @Override
    protected String getHintText() {
        return "请选择要采集档案的学生，并设置采集日期范围（开始日期 - 结束日期）：";
    }

    @Override
    protected String formatStudentInfo(StudentInfo student) {
        return String.format("%-10s [%s] [%s]", student.getRealName(), student.getGradeValue(), student.getGroup());
    }

    @Override
    protected void addExtraColumns(GridBagConstraints gbc, int row, StudentInfo student, JPanel studentPanel) {
        // 右侧：日期范围输入框（开始日期 - 结束日期）
        gbc.gridx = 2;
        gbc.weightx = 0;
        gbc.fill = GridBagConstraints.NONE;

        // 开始日期
        String lastWeekStart = TimeUtil.lastWeekStartIso();
        String lastWeekEnd = TimeUtil.lastWeekEndIso();

        JPanel datePanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        JTextField startDateField = new JTextField(lastWeekStart, 10);
        startDateField.setFont(UiTheme.plain(12));
        startDateField.setToolTipText("开始日期：yyyy-MM-dd");

        JLabel dashLabel = new JLabel("至");
        dashLabel.setFont(UiTheme.plain(12));

        JTextField endDateField = new JTextField(lastWeekEnd, 10);
        endDateField.setFont(UiTheme.plain(12));
        endDateField.setToolTipText("结束日期：yyyy-MM-dd");

        datePanel.add(startDateField);
        datePanel.add(dashLabel);
        datePanel.add(endDateField);

        startDateFields.put(student.getStudentId(), startDateField);
        endDateFields.put(student.getStudentId(), endDateField);
        studentPanel.add(datePanel, gbc);
    }

    @Override
    protected void addExtraButtons(JPanel buttonPanel) {
        JButton btnBatchSetDate = new JButton("批量设置日期");
        btnBatchSetDate.addActionListener(ev -> showBatchSetDateDialog());
        buttonPanel.add(btnBatchSetDate);
    }

    @Override
    protected void onOK(List<StudentInfo> selectedStudents) {
        Map<Integer, String[]> dateRangeMap = new HashMap<>();
        for (StudentInfo student : selectedStudents) {
            JTextField startDateField = startDateFields.get(student.getStudentId());
            JTextField endDateField = endDateFields.get(student.getStudentId());
            if (startDateField != null && endDateField != null) {
                String startDate = startDateField.getText().trim();
                String endDate = endDateField.getText().trim();
                if (!startDate.isEmpty() && !endDate.isEmpty()) {
                    dateRangeMap.put(student.getStudentId(), new String[]{startDate, endDate});
                }
            }
        }

        dispose();
        if (callback != null) {
            callback.onSelected(selectedStudents, dateRangeMap);
        }
    }

    private void showBatchSetDateDialog() {
        JTextField startInput = new JTextField(TimeUtil.lastWeekStartIso(), 10);
        JTextField endInput = new JTextField(TimeUtil.lastWeekEndIso(), 10);

        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 5));
        panel.add(new JLabel("开始日期："));
        panel.add(startInput);
        panel.add(new JLabel("至"));
        panel.add(endInput);

        Object[] message = {"请输入日期范围（格式：yyyy-MM-dd）：", panel};

        int option = JOptionPane.showConfirmDialog(this, message, "批量设置日期范围",
            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);

        if (option == JOptionPane.OK_OPTION) {
            String startStr = startInput.getText().trim();
            String endStr = endInput.getText().trim();
            if (TimeUtil.parseIso(startStr) == null || TimeUtil.parseIso(endStr) == null) {
                UiUtil.error(this, "日期格式错误！请使用 yyyy-MM-dd 格式（例如：2024-01-15）");
                return;
            }

            int count = 0;
            for (JCheckBox studentCheckBox : studentCheckBoxes) {
                if (studentCheckBox.isSelected()) {
                    Integer studentId = checkBoxToStudentId.get(studentCheckBox);
                    if (studentId != null) {
                        JTextField startDateField = startDateFields.get(studentId);
                        JTextField endDateField = endDateFields.get(studentId);
                        if (startDateField != null && endDateField != null) {
                            startDateField.setText(startStr);
                            endDateField.setText(endStr);
                            count++;
                        }
                    }
                }
            }

            UiUtil.info(this,
                String.format("已成功设置 %d 个学生的日期范围为：%s 至 %s", count, startStr, endStr),
                "成功");
        }
    }

    public interface ProfileCallback {
        void onSelected(List<StudentInfo> students, Map<Integer, String[]> dateRangeMap);
    }
}
