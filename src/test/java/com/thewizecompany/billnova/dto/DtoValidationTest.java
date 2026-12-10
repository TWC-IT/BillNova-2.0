package com.thewizecompany.billnova.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DtoValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private <T> Set<String> fieldsWithErrors(T dto) {
        Set<ConstraintViolation<T>> violations = validator.validate(dto);
        return violations.stream().map(v -> v.getPropertyPath().toString())
                .collect(java.util.stream.Collectors.toSet());
    }

    @Test
    void loginRequiresUsernameAndPassword() {
        LoginRequest request = new LoginRequest();
        assertThat(fieldsWithErrors(request)).contains("username", "password");
    }

    @Test
    void validLoginPasses() {
        LoginRequest request = new LoginRequest();
        request.setUsername("twc-admin");
        request.setPassword("Admin@123");
        assertThat(fieldsWithErrors(request)).isEmpty();
    }

    @Test
    void changePasswordRejectsWeakPassword() {
        ChangePasswordRequest request = new ChangePasswordRequest();
        request.setCurrentPassword("Admin@123");
        request.setNewPassword("abc");
        request.setConfirmNewPassword("abc");
        assertThat(fieldsWithErrors(request)).contains("newPassword");
    }

    @Test
    void createClientRejectsBadEmail() {
        CreateClientRequest request = new CreateClientRequest();
        request.setName("Acme");
        request.setEmail("not-an-email");
        request.setBillingAddress("1 Main St");
        assertThat(fieldsWithErrors(request)).contains("email");
    }

    @Test
    void createClientAcceptsValidInput() {
        CreateClientRequest request = new CreateClientRequest();
        request.setName("Acme");
        request.setEmail("acme@example.com");
        request.setBillingAddress("1 Main St");
        assertThat(fieldsWithErrors(request)).isEmpty();
    }

    @Test
    void createChangeOrderNeedsPositiveAmountWithCorrectMessage() {
        CreateChangeOrderRequest request = new CreateChangeOrderRequest();
        request.setProjectId(UUID.randomUUID());
        request.setDescription("extra work");

        Set<ConstraintViolation<CreateChangeOrderRequest>> missing = validator.validate(request);
        assertThat(missing).extracting(ConstraintViolation::getMessage).contains("Amount is required");

        request.setAmount(BigDecimal.ZERO);
        assertThat(fieldsWithErrors(request)).contains("amount");
        request.setAmount(new BigDecimal("10.00"));
        assertThat(fieldsWithErrors(request)).doesNotContain("amount");
    }

    @Test
    void updateChangeOrderRejectsNegativeAmountButAllowsNull() {
        UpdateChangeOrderRequest request = new UpdateChangeOrderRequest();
        assertThat(fieldsWithErrors(request)).doesNotContain("amount");
        request.setAmount(new BigDecimal("-5"));
        assertThat(fieldsWithErrors(request)).contains("amount");
    }

    @Test
    void projectContractAmountCannotBeNegative() {
        CreateProjectRequest create = new CreateProjectRequest();
        create.setName("Tower");
        create.setClientId(UUID.randomUUID());
        create.setClientContactId(UUID.randomUUID());
        create.setContractAmount(new BigDecimal("-1"));
        assertThat(fieldsWithErrors(create)).contains("contractAmount");

        UpdateProjectRequest update = new UpdateProjectRequest();
        update.setContractAmount(new BigDecimal("-1"));
        assertThat(fieldsWithErrors(update)).contains("contractAmount");
    }

    @Test
    void paymentNeedsAllocations() {
        PaymentRequest request = new PaymentRequest();
        request.setAmount(new BigDecimal("100"));
        request.setAllocations(List.of());
        assertThat(fieldsWithErrors(request)).contains("allocations");
    }
}
