package me.xpyex.software.feedback.ui;

import com.google.gson.JsonObject;
import java.awt.GridBagConstraints;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JTextField;
import me.xpyex.software.feedback.packet.both.StudentInfo;
import me.xpyex.software.feedback.ui.basic.BaseStudentSelectionDialog;
import me.xpyex.software.feedback.ui.basic.UiTheme;
import me.xpyex.software.feedback.ui.basic.UiUtil;
import me.xpyex.software.feedback.util.ConfigManager;

/**
 * 学生续费天数配置对话框
 * 布局：左边勾选框 + 中间学生信息 + 右边续费天数输入(实时保存)
 */
public class RenewStudentDialog extends BaseStudentSelectionDialog {
    // 内存中的续费配置，键为学生姓名，值为续费天数
    private static final Map<String, Integer> renewConfig = new HashMap<>();

    private final Map<Integer, JTextField> dayFields = new HashMap<>();
    private RenewCallback callback;

    private RenewStudentDialog(JFrame parent, RenewCallback callback) {
        super(parent, "续费学生卡");
        this.callback = callback;
        setSize(700, 600);
        initBaseUI();
    }

    /**
     * 显示学生续费对话框
     */
    public static void showDialog(JFrame parent, RenewCallback callback) {
        // 加载续费配置
        loadRenewConfig();

        RenewStudentDialog dialog = new RenewStudentDialog(parent, callback);
        dialog.setVisible(true);
    }

    /**
     * 加载续费配置到内存
     */
    private static void loadRenewConfig() {
        renewConfig.clear();
        JsonObject config = ConfigManager.loadConfig("renew");
        config.entrySet().forEach(entry ->
                                      renewConfig.put(entry.getKey(), entry.getValue().getAsInt())
        );
    }

    @Override
    protected String getHintText() {
        return "请选择要续费的学生，并设置续费天数 (修改后自动保存，0表示不续费)";
    }

    @Override
    protected String formatStudentInfo(StudentInfo student) {
        String cardType = StudentInfo.CardType.displayNameOf(student.getCardType());
        int expireDay = student.getExpireDay();
        return String.format("%-10s [%s] [%s] %s 剩余%d天",
            student.getRealName(), student.getGradeValue(), student.getGroup(), cardType, expireDay);
    }

    @Override
    protected void addExtraColumns(GridBagConstraints gbc, int row, StudentInfo student, JPanel studentPanel) {
        // 右侧：续费天数输入框
        gbc.gridx = 2;
        gbc.weightx = 0;
        gbc.fill = GridBagConstraints.NONE;

        // 从内存配置中加载默认值，默认为1(续1天)
        int defaultDays = renewConfig.getOrDefault(student.getRealName(), 1);

        JTextField dayField = new JTextField(String.valueOf(defaultDays), 5);
        dayField.setFont(UiTheme.plain(12));
        dayField.setHorizontalAlignment(JTextField.CENTER);
        dayFields.put(student.getStudentId(), dayField);

        // 实时更新内存配置
        UiUtil.onDocumentChange(dayField.getDocument(), () -> saveDayConfig(student.getRealName(), dayField));

        studentPanel.add(dayField, gbc);
    }

    @Override
    protected void onOK(List<StudentInfo> selectedStudents) {
        // 保存配置到文件
        JsonObject obj = new JsonObject();
        for (Map.Entry<String, Integer> entry : renewConfig.entrySet()) {
            obj.addProperty(entry.getKey(), entry.getValue());
        }
        ConfigManager.saveConfig("renew", obj);

        dispose();
        if (callback != null) {
            callback.onSelected(selectedStudents);
        }
    }

    private void saveDayConfig(String studentName, JTextField field) {
        try {
            String text = field.getText().trim();
            if (text.isEmpty()) return;

            int days = Integer.parseInt(text);
            if (days < 0) {
                UiUtil.error(this, "天数不能为负数！");
                field.setText("0");
                return;
            }

            // 只更新内存，不立即保存到文件
            renewConfig.put(studentName, days);

        } catch (NumberFormatException e) {
            UiUtil.error(this, "请输入有效的数字！");
            field.setText("0");
        }
    }

    public interface RenewCallback {
        void onSelected(List<StudentInfo> students);
    }
}
