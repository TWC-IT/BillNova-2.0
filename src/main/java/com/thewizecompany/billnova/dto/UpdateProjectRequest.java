package com.thewizecompany.billnova.dto;

import jakarta.validation.constraints.PositiveOrZero;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

@Getter
@Setter
public class UpdateProjectRequest {
    private String name;
    private String location;
    @PositiveOrZero(message = "Contract amount cannot be negative")
    private BigDecimal contractAmount;
    private UUID clientContactId;
}
