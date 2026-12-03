package com.shortlink.payment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

@Data
@TableName("payment_callbacks")
public class PaymentCallback {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String orderNo;
    private String provider;
    private String externalId;
    private Boolean signatureValid;
    private BigDecimal amount;
    private String processingResult;
    private String failReason;
    private String rawBody;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
