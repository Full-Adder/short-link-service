package com.shortlink.link.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Data;

/**
 * 修改短链（API #13）：只允许目标 URL / 备注 / 启停；出现 code 或 expiry 一律 4001。
 */
@Data
public class UpdateLinkRequest {

    private String targetUrl;
    private String remark;
    private Boolean enabled;

    private final Map<String, Object> unknownFields = new LinkedHashMap<>();

    @JsonAnySetter
    public void putUnknownField(String name, Object value) {
        unknownFields.put(name, value);
    }

    public boolean hasForbiddenField() {
        return unknownFields.containsKey("code") || unknownFields.containsKey("expiry");
    }

    public boolean isEmpty() {
        return targetUrl == null && remark == null && enabled == null;
    }
}
