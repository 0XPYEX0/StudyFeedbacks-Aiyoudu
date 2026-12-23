package me.xpyex.software.feedback.packet.out;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;
import me.xpyex.software.feedback.packet.both.AYDPacket;
import me.xpyex.software.feedback.packet.in.AYDResponse;

@Data
@Accessors(chain = true)
@NoArgsConstructor(staticName = "of")
public class MergePdf extends AYDPacket {
    public static final String url = "https://group.aiyoudu.cn/api2/student/study/printMergePdf";
    private List<String> urlPdfList = new ArrayList<>();

    @Override
    public AYDResponse sendToUrl() {
        return postTo(url);
    }

    public MergePdf add(String link) {
        urlPdfList.add(link);
        return this;
    }

    public MergePdf addAll(Collection<String> links) {
        urlPdfList.addAll(links);
        return this;
    }
}
