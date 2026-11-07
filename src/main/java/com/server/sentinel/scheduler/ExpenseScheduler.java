package com.server.sentinel.scheduler;

import com.server.sentinel.model.ExpenseSettingsDto;
import com.server.sentinel.service.ExpenseService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
public class ExpenseScheduler {

    private static final Logger log = LoggerFactory.getLogger(ExpenseScheduler.class);

    private final ExpenseService expenseService;
    private long lastRunTime = 0;

    public ExpenseScheduler(ExpenseService expenseService) {
        this.expenseService = expenseService;
    }

    /**
     * Kiem tra moi 1 phut xem da den luc tu dong quet email MB Bank chua
     */
    @Scheduled(fixedRate = 60000)
    public void checkAndSyncEmails() {
        ExpenseSettingsDto settings = expenseService.getSettings();
        if (!settings.isAutoSyncEnabled()) {
            return;
        }

        int intervalMinutes = Math.max(5, settings.getSyncIntervalMinutes());
        long intervalMs = intervalMinutes * 60 * 1000L;
        long now = System.currentTimeMillis();

        if (now - lastRunTime >= intervalMs) {
            lastRunTime = now;
            log.info("Dang thuc hien tu dong quet email MB Bank theo lich trinh (chu ky {} phut)...", intervalMinutes);
            try {
                expenseService.syncMbBankEmails();
            } catch (Exception e) {
                log.error("Loi trong qua trinh tu dong quet email MB Bank: {}", e.getMessage());
            }
        }
    }
}
