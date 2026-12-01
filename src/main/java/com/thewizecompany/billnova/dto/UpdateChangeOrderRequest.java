package com.thewizecompany.billnova.dto;

import com.thewizecompany.billnova.enums.ChangeOrderStatus;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

@Getter
@Setter
public class UpdateChangeOrderRequest {
    private String description;
    private BigDecimal amount;
    private ChangeOrderStatus status;
}
