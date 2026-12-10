package com.thewizecompany.billnova.support;

import com.thewizecompany.billnova.config.AppProperties;
import com.thewizecompany.billnova.entity.BaseEntity;
import com.thewizecompany.billnova.entity.ChangeOrder;
import com.thewizecompany.billnova.entity.ClientContact;
import com.thewizecompany.billnova.entity.Clients;
import com.thewizecompany.billnova.entity.Invoice;
import com.thewizecompany.billnova.entity.Project;
import com.thewizecompany.billnova.entity.Users;
import com.thewizecompany.billnova.enums.BillingStatus;
import com.thewizecompany.billnova.enums.ChangeOrderStatus;
import com.thewizecompany.billnova.enums.InvoiceStatus;
import com.thewizecompany.billnova.enums.InvoiceType;
import com.thewizecompany.billnova.enums.ProjectStatus;
import com.thewizecompany.billnova.enums.Role;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Small factory methods shared by the unit tests. */
public final class TestData {

    public static final String ACCESS_SECRET = "access-secret-access-secret-access-secret-0123456789";
    public static final String REFRESH_SECRET = "refresh-secret-refresh-secret-refresh-secret-0123456789";

    private TestData() {
    }

    public static AppProperties props() {
        AppProperties props = new AppProperties();
        props.getSecurity().getJwt().setAccessTokenSecret(ACCESS_SECRET);
        props.getSecurity().getJwt().setRefreshTokenSecret(REFRESH_SECRET);
        props.getSecurity().getJwt().setAccessTokenExpiryMs(900_000L);
        props.getSecurity().getJwt().setRefreshTokenExpiryMs(604_800_000L);
        props.setResetEmail("admin@example.com");
        props.setPasswordResetUrl("http://localhost:5173");
        return props;
    }

    public static <T extends BaseEntity> T withId(T entity) {
        entity.setId(UUID.randomUUID());
        return entity;
    }

    public static Users user(String username, boolean active) {
        Users user = Users.builder()
                .firstName("System")
                .lastName("Admin")
                .username(username)
                .passwordHash("$2a$04$hash")
                .role(Role.ADMIN)
                .isActive(active)
                .build();
        return withId(user);
    }

    public static Clients client() {
        return withId(Clients.builder().name("Acme").email("acme@example.com").billingAddress("1 Main St").build());
    }

    public static ClientContact contact(UUID clientId) {
        return withId(ClientContact.builder().name("Jane").email("jane@example.com").clientId(clientId).build());
    }

    public static Project project(UUID clientId, UUID contactId, String contractAmount) {
        BigDecimal amount = new BigDecimal(contractAmount);
        return withId(Project.builder()
                .code("J-TWC-2026-001")
                .name("Tower A")
                .status(ProjectStatus.ONGOING)
                .contractAmount(amount)
                .totalAmount(amount)
                .clientId(clientId)
                .clientContactId(contactId)
                .build());
    }

    public static ChangeOrder changeOrder(UUID projectId, String amount, ChangeOrderStatus status) {
        return withId(ChangeOrder.builder()
                .code("J-TWC-2026-001-COR-001")
                .projectId(projectId)
                .amount(new BigDecimal(amount))
                .status(status)
                .build());
    }

    public static Invoice invoice(UUID projectId, UUID clientId, String amount, InvoiceStatus status, InvoiceType type) {
        return withId(Invoice.builder()
                .projectId(projectId)
                .clientId(clientId)
                .code("INV-2026-001")
                .amount(new BigDecimal(amount))
                .invoiceDate(LocalDate.of(2026, 1, 15))
                .billingStatus(BillingStatus.PARTIAL)
                .invoiceType(type)
                .status(status)
                .build());
    }
}
