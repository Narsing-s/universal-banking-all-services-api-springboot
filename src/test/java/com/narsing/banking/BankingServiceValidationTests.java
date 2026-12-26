package com.narsing.banking;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BankingServiceValidationTests {
    private JdbcTemplate db;
    private BankingService service;

    @BeforeEach
    void setUp() {
        db = mock(JdbcTemplate.class);
        service = new BankingService(db, new ObjectMapper(), mock(BankingNotificationService.class));
    }

    @Test
    void rtgsRejectsAmountsBelowMuleMinimumBeforeDatabaseAccess() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
            () -> service.transfer("RTGS", Map.of("fromAccount", "111111111111",
                "beneficiaryAccount", "222222222222", "amount", new BigDecimal("199999.99"),
                "ifscCode", "ABCD0123456")));
        assertEquals(400, ex.getStatusCode().value());
        assertTrue(ex.getReason().contains("200,000"));
        verifyNoInteractions(db);
    }

    @Test
    void bankRailTransferRequiresValidIfsc() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
            () -> service.transfer("IMPS", Map.of("fromAccount", "111111111111",
                "beneficiaryAccount", "222222222222", "amount", new BigDecimal("100"),
                "ifscCode", "INVALID")));
        assertEquals(400, ex.getStatusCode().value());
        assertTrue(ex.getReason().contains("IFSC"));
        verifyNoInteractions(db);
    }

    @Test
    void transferRejectsSelfTransfer() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
            () -> service.transfer("NEFT", Map.of("fromAccount", "111111111111",
                "beneficiaryAccount", "111111111111", "amount", new BigDecimal("100"),
                "ifscCode", "ABCD0123456")));
        assertEquals(400, ex.getStatusCode().value());
        verifyNoInteractions(db);
    }
}
