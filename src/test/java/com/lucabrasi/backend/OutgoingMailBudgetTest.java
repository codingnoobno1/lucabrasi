package com.lucabrasi.backend;

import static org.junit.jupiter.api.Assertions.*;

import com.lucabrasi.backend.customer.OutgoingMailBudget;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@org.springframework.test.context.TestExecutionListeners(listeners=com.lucabrasi.backend.InventoryFixtureListener.class,mergeMode=org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@SpringBootTest
@ActiveProfiles("test")
class OutgoingMailBudgetTest {

    @Autowired
    OutgoingMailBudget budget;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void clear() {
        jdbc.update("DELETE FROM mail_send_attempts");
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM mail_send_attempts");
    }

    @Test
    void operationalMailLeavesRoomForAuthentication() {
        for (int i = 0; i < 8; i++) jdbc.update(
            "INSERT INTO mail_send_attempts(attempted_at,authentication_mail) VALUES(?,FALSE)",
            Timestamp.from(Instant.now().minusSeconds(120))
        );
        assertFalse(budget.acquire(false));
        assertTrue(budget.acquire(true));
        assertTrue(budget.acquire(true));
        assertFalse(budget.acquire(true));
    }

    @Test
    void concurrentWorkersShareTheMinuteBudget() throws Exception {
        try (var workers = Executors.newFixedThreadPool(8)) {
            var tasks = new ArrayList<Callable<Boolean>>();
            for (int i = 0; i < 8; i++) tasks.add(() -> budget.acquire(true));
            long accepted = 0;
            for (var result : workers.invokeAll(tasks))
                if (result.get()) accepted++;
            assertEquals(5, accepted);
            assertEquals(
                5,
                jdbc.queryForObject(
                    "SELECT COUNT(*) FROM mail_send_attempts",
                    Integer.class
                )
            );
        }
    }
}
