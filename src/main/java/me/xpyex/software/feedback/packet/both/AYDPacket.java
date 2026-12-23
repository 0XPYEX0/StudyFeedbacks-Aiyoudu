package me.xpyex.software.feedback.packet.both;

import lombok.Data;
import me.xpyex.software.feedback.packet.in.AYDResponse;
import me.xpyex.software.feedback.util.AiyouduUtil;
import me.xpyex.software.feedback.util.GsonUtil;

@Data
public abstract class AYDPacket {
    public String toJsonStr(boolean pretty) {
        return GsonUtil.toJsonStr(this, pretty);
    }

    /**
     * 将本数据包 POST 到目标接口并解析响应
     */
    public AYDResponse sendToUrl() {
        throw new UnsupportedOperationException("该方法体未实现");
    }

    /**
     * 将本数据包序列化后 POST 到指定接口
     */
    protected AYDResponse postTo(String url) {
        return AiyouduUtil.toResponse(AiyouduUtil.postUrlWithToken(url, this));
    }
}
