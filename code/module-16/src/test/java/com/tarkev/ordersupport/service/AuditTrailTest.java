package com.tarkev.ordersupport.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest(properties = "management.tracing.export.enabled=false")
class AuditTrailTest {
    @Autowired
    JdbcClient jdbc;

    @Test
    void rowsCanBeAddedAndNeverChanged() {
        jdbc.sql("insert into audit_event (actor, role, action, target, outcome) values ('I-7', 'inspector', 'test', 'r-1', '200')")
                .update();
        assertThrows(DataAccessException.class, () -> jdbc.sql("update audit_event set actor = 'nobody'").update());
        assertThrows(DataAccessException.class, () -> jdbc.sql("delete from audit_event").update());
        assertThrows(DataAccessException.class, () -> jdbc.sql("truncate audit_event").update());
        assertEquals(0, jdbc.sql("select count(*) from audit_event where actor = 'nobody'").query(Long.class).single());
    }
}
