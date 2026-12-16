package com.thewizecompany.billnova.service;

import com.thewizecompany.billnova.enums.SequenceType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SequenceServiceTest {

    @Mock JdbcTemplate jdbcTemplate;
    @InjectMocks SequenceService service;

    @Test
    void returnsNextValueFromAtomicUpsert() {
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), eq("INVOICE"), eq(2026))).thenReturn(7);

        assertThat(service.nextSequence(SequenceType.INVOICE, 2026)).isEqualTo(7);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForObject(sql.capture(), eq(Integer.class), eq("INVOICE"), eq(2026));
        assertThat(sql.getValue()).contains("ON CONFLICT").contains("RETURNING last_sequence");
    }
}
