package com.thewizecompany.billnova.dto;

import com.thewizecompany.billnova.enums.ChangeOrderStatus;
import jakarta.validation.constraints.DecimalMin;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

@Getter
@Setter
public class UpdateChangeOrderRequest {
    private String description;
    @DecimalMin(value = "0.01", message = "Amount must be greater than zero")
    private BigDecimal amount;
    private ChangeOrderStatus status;
}
