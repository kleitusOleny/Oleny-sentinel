package com.server.sentinel.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.server.sentinel.entity.ExpenseCategoryEntity;
import com.server.sentinel.entity.ExpenseSettingsEntity;
import com.server.sentinel.entity.ExpenseTransactionEntity;
import com.server.sentinel.model.ExpenseCategoryDto;
import com.server.sentinel.model.ExpenseOverviewDto;
import com.server.sentinel.model.ExpenseSettingsDto;
import com.server.sentinel.model.ExpenseTransactionDto;
import com.server.sentinel.repository.ExpenseCategoryRepository;
import com.server.sentinel.repository.ExpenseSettingsRepository;
import com.server.sentinel.repository.ExpenseTransactionRepository;
import jakarta.annotation.PostConstruct;
import jakarta.mail.*;
import jakarta.mail.internet.MimeMultipart;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class ExpenseService {

    private static final Logger log = LoggerFactory.getLogger(ExpenseService.class);

    private final ExpenseCategoryRepository categoryRepository;
    private final ExpenseTransactionRepository transactionRepository;
    private final ExpenseSettingsRepository settingsRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final String basePath;
    private final String categoriesBackupPath;
    private final String transactionsBackupPath;
    private final String settingsBackupPath;

    public ExpenseService(
            ExpenseCategoryRepository categoryRepository,
            ExpenseTransactionRepository transactionRepository,
            ExpenseSettingsRepository settingsRepository) {
        this.categoryRepository = categoryRepository;
        this.transactionRepository = transactionRepository;
        this.settingsRepository = settingsRepository;

        String os = System.getProperty("os.name").toLowerCase();
        this.basePath = os.contains("win") ? "./config" : "/app/config";
        this.categoriesBackupPath = basePath + "/expense_categories.json";
        this.transactionsBackupPath = basePath + "/expense_transactions.json";
        this.settingsBackupPath = basePath + "/expense_settings.json";
    }

    @PostConstruct
    public void init() {
        log.info("Khoi tao ExpenseService voi MySQL Database...");
        migrateOrInitCategories();
        migrateOrInitTransactions();
        migrateOrInitSettings();
    }

    // ==========================================
    // INITIALIZATION & MIGRATION FROM JSON TO MYSQL
    // ==========================================

    private void migrateOrInitCategories() {
        try {
            long count = categoryRepository.count();
            if (count > 0) {
                log.info("MySQL da co {} danh muc chi tieu.", count);
                return;
            }

            // Neu MySQL chua co, kiem tra file JSON backup de import
            File file = new File(categoriesBackupPath);
            if (file.exists()) {
                List<ExpenseCategoryDto> jsonList = objectMapper.readValue(file, new TypeReference<List<ExpenseCategoryDto>>() {});
                if (jsonList != null && !jsonList.isEmpty()) {
                    List<ExpenseCategoryEntity> entities = jsonList.stream().map(this::toCategoryEntity).collect(Collectors.toList());
                    categoryRepository.saveAll(entities);
                    log.info("Da import {} danh muc tu JSON vao MySQL thanh cong.", entities.size());
                    return;
                }
            }

            // Neu chua co ca o JSON, khoi tao mac dinh
            List<ExpenseCategoryDto> defaults = Arrays.asList(
                    new ExpenseCategoryDto("food", "Ăn uống", "#f43f5e", "utensils", 3000000.0, true),
                    new ExpenseCategoryDto("shopping", "Mua sắm", "#ec4899", "shopping-bag", 1500000.0, true),
                    new ExpenseCategoryDto("housing", "Nhà cửa & Hóa đơn", "#8b5cf6", "home", 2500000.0, true),
                    new ExpenseCategoryDto("transport", "Di chuyển", "#3b82f6", "truck", 1000000.0, true),
                    new ExpenseCategoryDto("entertainment", "Giải trí", "#06b6d4", "sparkles", 1000000.0, true),
                    new ExpenseCategoryDto("health", "Sức khỏe", "#10b981", "heart", 500000.0, true),
                    new ExpenseCategoryDto("savings", "Tiết kiệm & Đầu tư", "#f59e0b", "trending-up", 2000000.0, true),
                    new ExpenseCategoryDto("other", "Khác", "#64748b", "tag", 1000000.0, true)
            );
            List<ExpenseCategoryEntity> entities = defaults.stream().map(this::toCategoryEntity).collect(Collectors.toList());
            categoryRepository.saveAll(entities);
            backupCategoriesToJson();
            log.info("Da tao {} danh muc mac dinh vao MySQL.", entities.size());
        } catch (Exception e) {
            log.error("Loi khi khoi tao danh muc chi tieu trong MySQL: {}", e.getMessage(), e);
        }
    }

    private void migrateOrInitTransactions() {
        try {
            long count = transactionRepository.count();
            if (count > 0) {
                log.info("MySQL da co {} giao dich chi tieu.", count);
                return;
            }

            File file = new File(transactionsBackupPath);
            if (file.exists()) {
                List<ExpenseTransactionDto> jsonList = objectMapper.readValue(file, new TypeReference<List<ExpenseTransactionDto>>() {});
                if (jsonList != null && !jsonList.isEmpty()) {
                    List<ExpenseTransactionEntity> entities = jsonList.stream().map(this::toTransactionEntity).collect(Collectors.toList());
                    transactionRepository.saveAll(entities);
                    log.info("Da import {} giao dich tu JSON vao MySQL thanh cong.", entities.size());
                }
            }
        } catch (Exception e) {
            log.error("Loi khi import giao dich tu JSON vao MySQL: {}", e.getMessage(), e);
        }
    }

    private void migrateOrInitSettings() {
        try {
            Optional<ExpenseSettingsEntity> opt = settingsRepository.findById(1L);
            if (opt.isPresent()) {
                return;
            }

            ExpenseSettingsEntity entity = new ExpenseSettingsEntity();
            File file = new File(settingsBackupPath);
            if (file.exists()) {
                ExpenseSettingsDto dto = objectMapper.readValue(file, ExpenseSettingsDto.class);
                if (dto != null) {
                    entity = toSettingsEntity(dto);
                }
            }
            entity.setId(1L);
            settingsRepository.save(entity);
            log.info("Da khoi tao ExpenseSettings trong MySQL.");
        } catch (Exception e) {
            log.error("Loi khi khoi tao ExpenseSettings trong MySQL: {}", e.getMessage(), e);
        }
    }

    // ==========================================
    // BACKUP JSON UTILS
    // ==========================================

    private void backupCategoriesToJson() {
        try {
            File file = new File(categoriesBackupPath);
            if (file.getParentFile() != null) file.getParentFile().mkdirs();
            List<ExpenseCategoryDto> list = getAllCategories();
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file, list);
        } catch (Exception e) {
            log.warn("Loi ghi backup categories JSON: {}", e.getMessage());
        }
    }

    private void backupTransactionsToJson() {
        try {
            File file = new File(transactionsBackupPath);
            if (file.getParentFile() != null) file.getParentFile().mkdirs();
            List<ExpenseTransactionDto> list = transactionRepository.findAll().stream()
                    .map(this::toTransactionDto)
                    .sorted(Comparator.comparing(ExpenseTransactionDto::getDate, Comparator.nullsLast(Comparator.reverseOrder())))
                    .collect(Collectors.toList());
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file, list);
        } catch (Exception e) {
            log.warn("Loi ghi backup transactions JSON: {}", e.getMessage());
        }
    }

    private void backupSettingsToJson(ExpenseSettingsDto dto) {
        try {
            File file = new File(settingsBackupPath);
            if (file.getParentFile() != null) file.getParentFile().mkdirs();
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file, dto);
        } catch (Exception e) {
            log.warn("Loi ghi backup settings JSON: {}", e.getMessage());
        }
    }

    // ==========================================
    // CATEGORY CRUD (MYSQL)
    // ==========================================

    @Cacheable("expenseCategories")
    public List<ExpenseCategoryDto> getAllCategories() {
        return categoryRepository.findAll().stream()
                .map(this::toCategoryDto)
                .collect(Collectors.toList());
    }

    public ExpenseCategoryDto getCategoryById(String id) {
        return categoryRepository.findById(id).map(this::toCategoryDto).orElse(null);
    }

    @Transactional
    @CacheEvict(value = {"expenseOverview", "expenseCategories"}, allEntries = true)
    public ExpenseCategoryDto saveCategory(ExpenseCategoryDto dto) {
        String catId = dto.getId();
        if (catId == null || catId.trim().isEmpty()) {
            catId = "cat_" + UUID.randomUUID().toString().substring(0, 8);
        }

        ExpenseCategoryEntity entity = categoryRepository.findById(catId).orElse(new ExpenseCategoryEntity());
        entity.setId(catId);
        if (dto.getName() != null && !dto.getName().trim().isEmpty()) {
            entity.setName(dto.getName().trim());
        } else if (entity.getName() == null) {
            entity.setName("Danh mục mới");
        }
        entity.setBudgetLimit(dto.getBudgetLimit());
        if (dto.getColor() != null && !dto.getColor().trim().isEmpty()) {
            entity.setColor(dto.getColor());
        } else if (entity.getColor() == null) {
            entity.setColor("#6366f1");
        }
        if (dto.getIcon() != null && !dto.getIcon().trim().isEmpty()) {
            entity.setIcon(dto.getIcon());
        } else if (entity.getIcon() == null) {
            entity.setIcon("tag");
        }
        if (dto.isDefault() != null) {
            entity.setDefault(dto.isDefault());
        }

        categoryRepository.save(entity);
        backupCategoriesToJson();
        return toCategoryDto(entity);
    }

    @Transactional
    @CacheEvict(value = {"expenseOverview", "expenseCategories"}, allEntries = true)
    public boolean deleteCategory(String id) {
        if (categoryRepository.existsById(id)) {
            categoryRepository.deleteById(id);
            backupCategoriesToJson();
            return true;
        }
        return false;
    }

    // ==========================================
    // TRANSACTION CRUD (MYSQL)
    // ==========================================

    public List<ExpenseTransactionDto> getTransactions(String month, String categoryId, String search) {
        String filterCat = (categoryId != null && !categoryId.trim().isEmpty() && !"all".equalsIgnoreCase(categoryId)) ? categoryId.trim() : null;
        String filterMonth = (month != null && !month.trim().isEmpty()) ? month.trim() : null;
        String filterSearch = (search != null && !search.trim().isEmpty()) ? search.trim() : null;

        return transactionRepository.findFiltered(filterMonth, filterCat, filterSearch).stream()
                .map(this::toTransactionDto)
                .collect(Collectors.toList());
    }

    @Transactional
    @CacheEvict(value = "expenseOverview", allEntries = true)
    public ExpenseTransactionDto createTransaction(ExpenseTransactionDto dto) {
        if (dto.getId() == null || dto.getId().trim().isEmpty()) {
            dto.setId(UUID.randomUUID().toString());
        }
        if (dto.getDate() == null || dto.getDate().trim().isEmpty()) {
            dto.setDate(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        }
        if (dto.getType() == null || dto.getType().trim().isEmpty()) {
            dto.setType("EXPENSE");
        }
        if (dto.getSource() == null || dto.getSource().trim().isEmpty()) {
            dto.setSource("MANUAL");
        }
        if (dto.getCreatedAt() <= 0) {
            dto.setCreatedAt(System.currentTimeMillis());
        }

        if (dto.getCategoryId() != null) {
            Optional<ExpenseCategoryEntity> catOpt = categoryRepository.findById(dto.getCategoryId());
            dto.setCategoryName(catOpt.map(ExpenseCategoryEntity::getName).orElse("Khác"));
        } else {
            dto.setCategoryId("other");
            dto.setCategoryName("Khác");
        }

        ExpenseTransactionEntity entity = toTransactionEntity(dto);
        transactionRepository.save(entity);
        backupTransactionsToJson();
        return dto;
    }

    @Transactional
    @CacheEvict(value = "expenseOverview", allEntries = true)
    public ExpenseTransactionDto updateTransaction(String id, ExpenseTransactionDto dto) {
        ExpenseTransactionEntity existing = transactionRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy giao dịch với ID: " + id));

        existing.setAmount(dto.getAmount());
        existing.setType(dto.getType());
        existing.setCategoryId(dto.getCategoryId());
        if (dto.getCategoryId() != null) {
            Optional<ExpenseCategoryEntity> catOpt = categoryRepository.findById(dto.getCategoryId());
            existing.setCategoryName(catOpt.map(ExpenseCategoryEntity::getName).orElse("Khác"));
        }
        existing.setDate(dto.getDate());
        existing.setDescription(dto.getDescription());
        if (dto.getAccountNumber() != null) {
            existing.setAccountNumber(dto.getAccountNumber());
        }

        transactionRepository.save(existing);
        backupTransactionsToJson();
        return toTransactionDto(existing);
    }

    @Transactional
    @CacheEvict(value = "expenseOverview", allEntries = true)
    public boolean deleteTransaction(String id) {
        if (transactionRepository.existsById(id)) {
            transactionRepository.deleteById(id);
            backupTransactionsToJson();
            return true;
        }
        return false;
    }

    // ==========================================
    // OVERVIEW & STATISTICS
    // ==========================================

    @Cacheable(value = "expenseOverview", key = "#month == null || #month.isBlank() ? 'current' : #month.trim()")
    public ExpenseOverviewDto getOverview(String month) {
        if (month == null || month.trim().isEmpty()) {
            month = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM"));
        }

        final String targetMonth = month;
        List<ExpenseTransactionEntity> monthTransactions = transactionRepository.findByDateStartingWithOrderByDateDesc(targetMonth);

        double totalSpent = 0.0;
        double totalIncome = 0.0;
        Map<String, Double> categorySpentMap = new HashMap<>();
        Map<String, Integer> categoryCountMap = new HashMap<>();
        Map<String, Double> dailyMap = new TreeMap<>();

        for (ExpenseTransactionEntity t : monthTransactions) {
            if ("EXPENSE".equalsIgnoreCase(t.getType())) {
                totalSpent += t.getAmount();

                String catId = t.getCategoryId() != null ? t.getCategoryId() : "other";
                categorySpentMap.put(catId, categorySpentMap.getOrDefault(catId, 0.0) + t.getAmount());
                categoryCountMap.put(catId, categoryCountMap.getOrDefault(catId, 0) + 1);

                String dateKey = t.getDate().length() >= 10 ? t.getDate().substring(0, 10) : t.getDate();
                dailyMap.put(dateKey, dailyMap.getOrDefault(dateKey, 0.0) + t.getAmount());
            } else if ("INCOME".equalsIgnoreCase(t.getType())) {
                totalIncome += t.getAmount();
            }
        }

        List<ExpenseCategoryEntity> allCategories = categoryRepository.findAll();
        double totalBudget = 0.0;
        List<ExpenseOverviewDto.CategoryProgressDto> progressList = new ArrayList<>();
        for (ExpenseCategoryEntity cat : allCategories) {
            totalBudget += cat.getBudgetLimit();
            double spent = categorySpentMap.getOrDefault(cat.getId(), 0.0);
            int count = categoryCountMap.getOrDefault(cat.getId(), 0);
            progressList.add(new ExpenseOverviewDto.CategoryProgressDto(
                    cat.getId(),
                    cat.getName(),
                    cat.getColor(),
                    cat.getIcon(),
                    spent,
                    cat.getBudgetLimit(),
                    count
            ));
        }

        progressList.sort(Comparator.comparing(ExpenseOverviewDto.CategoryProgressDto::getSpent, Comparator.reverseOrder()));

        ExpenseOverviewDto overview = new ExpenseOverviewDto();
        overview.setMonth(targetMonth);
        overview.setTotalSpent(totalSpent);
        overview.setTotalIncome(totalIncome);
        overview.setTotalBudget(totalBudget);
        overview.setRemainingBudget(Math.max(0, totalBudget - totalSpent));
        overview.setBudgetUsagePercent(totalBudget > 0 ? (totalSpent / totalBudget) * 100.0 : 0.0);
        overview.setCategories(progressList);
        overview.setDailySpending(dailyMap);

        List<ExpenseTransactionDto> recent = monthTransactions.stream()
                .limit(10)
                .map(this::toTransactionDto)
                .collect(Collectors.toList());
        overview.setRecentTransactions(recent);

        return overview;
    }

    // ==========================================
    // SETTINGS & EMAIL SYNC (MYSQL)
    // ==========================================

    public ExpenseSettingsDto getSettings() {
        ExpenseSettingsEntity entity = settingsRepository.findById(1L).orElseGet(ExpenseSettingsEntity::new);
        ExpenseSettingsDto copy = toSettingsDto(entity);
        copy.setEmailPassword(entity.getEmailPassword() != null && !entity.getEmailPassword().isEmpty() ? "********" : "");
        return copy;
    }

    public synchronized ExpenseSettingsDto updateSettings(ExpenseSettingsDto newSettings) {
        ExpenseSettingsEntity entity = settingsRepository.findById(1L).orElseGet(ExpenseSettingsEntity::new);

        if (newSettings.getEmailAccount() != null) {
            entity.setEmailAccount(newSettings.getEmailAccount().trim());
        }
        if (newSettings.getEmailPassword() != null && !newSettings.getEmailPassword().equals("********")) {
            entity.setEmailPassword(newSettings.getEmailPassword().trim());
        }
        if (newSettings.getImapHost() != null && !newSettings.getImapHost().trim().isEmpty()) {
            entity.setImapHost(newSettings.getImapHost().trim());
        }
        if (newSettings.getImapPort() > 0) {
            entity.setImapPort(newSettings.getImapPort());
        }
        entity.setImapSsl(newSettings.isImapSsl());
        entity.setSenderFilter(newSettings.getSenderFilter());
        entity.setSubjectFilter(newSettings.getSubjectFilter());
        entity.setAutoSyncEnabled(newSettings.isAutoSyncEnabled());
        if (newSettings.getSyncIntervalMinutes() > 0) {
            entity.setSyncIntervalMinutes(newSettings.getSyncIntervalMinutes());
        }

        settingsRepository.save(entity);
        backupSettingsToJson(toSettingsDto(entity));
        return getSettings();
    }

    public boolean testEmailConnection() throws Exception {
        ExpenseSettingsEntity entity = settingsRepository.findById(1L)
                .orElseThrow(() -> new IllegalArgumentException("Chưa cấu hình tài khoản hoặc mật khẩu email."));

        if (entity.getEmailAccount() == null || entity.getEmailAccount().isEmpty()
                || entity.getEmailPassword() == null || entity.getEmailPassword().isEmpty()) {
            throw new IllegalArgumentException("Chưa cấu hình tài khoản hoặc mật khẩu email.");
        }

        Properties props = new Properties();
        props.put("mail.store.protocol", "imaps");
        props.put("mail.imaps.host", entity.getImapHost());
        props.put("mail.imaps.port", String.valueOf(entity.getImapPort()));
        props.put("mail.imaps.ssl.enable", String.valueOf(entity.isImapSsl()));
        props.put("mail.imaps.timeout", "10000");
        props.put("mail.imaps.connectiontimeout", "10000");

        Session session = Session.getInstance(props);
        Store store = session.getStore("imaps");
        try {
            store.connect(entity.getImapHost(), entity.getEmailAccount(), entity.getEmailPassword());
            return true;
        } finally {
            if (store != null && store.isConnected()) {
                store.close();
            }
        }
    }

    @CacheEvict(value = "expenseOverview", allEntries = true)
    public synchronized Map<String, Object> syncMbBankEmails() {
        ExpenseSettingsEntity entity = settingsRepository.findById(1L).orElseGet(ExpenseSettingsEntity::new);

        if (entity.getEmailAccount() == null || entity.getEmailAccount().isEmpty()
                || entity.getEmailPassword() == null || entity.getEmailPassword().isEmpty()) {
            return Map.of("status", "error", "message", "Chưa cấu hình tài khoản hoặc mật khẩu email.");
        }

        int newTransactionsCount = 0;
        int checkedEmailsCount = 0;
        Store store = null;
        Folder inbox = null;

        try {
            Properties props = new Properties();
            props.put("mail.store.protocol", "imaps");
            props.put("mail.imaps.host", entity.getImapHost());
            props.put("mail.imaps.port", String.valueOf(entity.getImapPort()));
            props.put("mail.imaps.ssl.enable", String.valueOf(entity.isImapSsl()));
            props.put("mail.imaps.timeout", "15000");
            props.put("mail.imaps.connectiontimeout", "15000");

            Session session = Session.getInstance(props);
            store = session.getStore("imaps");
            store.connect(entity.getImapHost(), entity.getEmailAccount(), entity.getEmailPassword());

            inbox = store.getFolder("INBOX");
            inbox.open(Folder.READ_ONLY);

            int totalMsgs = inbox.getMessageCount();
            int startMsg = Math.max(1, totalMsgs - 100);
            Message[] messages = inbox.getMessages(startMsg, totalMsgs);

            String senderFilter = (entity.getSenderFilter() != null ? entity.getSenderFilter().toLowerCase().trim() : "mbbank");
            String subjectFilter = (entity.getSubjectFilter() != null ? entity.getSubjectFilter().toLowerCase().trim() : "");

            List<ExpenseCategoryDto> currentCategories = getAllCategories();
            List<ExpenseTransactionEntity> newEntities = new ArrayList<>();

            for (int i = messages.length - 1; i >= 0; i--) {
                Message msg = messages[i];
                checkedEmailsCount++;

                Address[] fromArr = msg.getFrom();
                String fromStr = fromArr != null && fromArr.length > 0 ? fromArr[0].toString().toLowerCase() : "";
                if (!senderFilter.isEmpty() && !fromStr.contains(senderFilter)) {
                    continue;
                }

                String subject = msg.getSubject() != null ? msg.getSubject() : "";
                if (!subjectFilter.isEmpty() && !subject.toLowerCase().contains(subjectFilter)) {
                    continue;
                }

                String[] msgIdHeaders = msg.getHeader("Message-ID");
                String messageId = (msgIdHeaders != null && msgIdHeaders.length > 0)
                        ? msgIdHeaders[0]
                        : ("mb_" + (msg.getReceivedDate() != null ? msg.getReceivedDate().getTime() : "") + "_" + msg.getSize());

                // Kiem tra trong MySQL xem message_id da ton tai chua
                if (transactionRepository.findByEmailMessageId(messageId).isPresent()) {
                    continue;
                }

                String body = extractMessageContent(msg);
                Optional<ExpenseTransactionDto> optTx = MbBankEmailParser.parseEmail(
                        subject, body, msg.getReceivedDate() != null ? msg.getReceivedDate() : msg.getSentDate(), messageId);

                if (optTx.isPresent()) {
                    ExpenseTransactionDto tx = optTx.get();
                    String catId = MbBankEmailParser.categorizeTransaction(tx.getDescription(), currentCategories);
                    tx.setCategoryId(catId);
                    Optional<ExpenseCategoryEntity> catOpt = categoryRepository.findById(catId);
                    tx.setCategoryName(catOpt.map(ExpenseCategoryEntity::getName).orElse("Khác"));

                    newEntities.add(toTransactionEntity(tx));
                    newTransactionsCount++;
                }
            }

            if (!newEntities.isEmpty()) {
                transactionRepository.saveAll(newEntities);
                backupTransactionsToJson();
            }

            String nowStr = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            entity.setLastSyncTime(nowStr);
            entity.setLastSyncStatus("SUCCESS");
            entity.setLastSyncError(null);
            entity.setTotalSyncedCount(entity.getTotalSyncedCount() + newTransactionsCount);
            settingsRepository.save(entity);
            backupSettingsToJson(toSettingsDto(entity));

            log.info("Dong bo MB Bank Email thanh cong: {} email kiem tra, {} giao dich moi vao MySQL.", checkedEmailsCount, newTransactionsCount);

            return Map.of(
                    "status", "success",
                    "message", "Đồng bộ hoàn tất! Đã thêm " + newTransactionsCount + " giao dịch mới từ " + checkedEmailsCount + " email đã kiểm tra vào cơ sở dữ liệu MySQL.",
                    "newTransactionsCount", newTransactionsCount,
                    "checkedEmailsCount", checkedEmailsCount
            );

        } catch (Exception e) {
            log.error("Loi dong bo MB Bank Email: {}", e.getMessage(), e);
            String nowStr = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            entity.setLastSyncTime(nowStr);
            entity.setLastSyncStatus("ERROR");
            entity.setLastSyncError(e.getMessage());
            settingsRepository.save(entity);
            backupSettingsToJson(toSettingsDto(entity));

            return Map.of("status", "error", "message", "Lỗi đồng bộ email: " + e.getMessage());
        } finally {
            try {
                if (inbox != null && inbox.isOpen()) inbox.close(false);
                if (store != null && store.isConnected()) store.close();
            } catch (Exception ignored) {}
        }
    }

    private String extractMessageContent(Part part) throws Exception {
        if (part.isMimeType("text/plain")) {
            return (String) part.getContent();
        } else if (part.isMimeType("text/html")) {
            return (String) part.getContent();
        } else if (part.isMimeType("multipart/*")) {
            MimeMultipart mp = (MimeMultipart) part.getContent();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < mp.getCount(); i++) {
                BodyPart bp = mp.getBodyPart(i);
                sb.append(extractMessageContent(bp)).append("\n");
            }
            return sb.toString();
        }
        return "";
    }

    // ==========================================
    // MAPPERS
    // ==========================================

    private ExpenseCategoryDto toCategoryDto(ExpenseCategoryEntity e) {
        return new ExpenseCategoryDto(e.getId(), e.getName(), e.getColor(), e.getIcon(), e.getBudgetLimit(), e.isDefault());
    }

    private ExpenseCategoryEntity toCategoryEntity(ExpenseCategoryDto d) {
        return new ExpenseCategoryEntity(d.getId(), d.getName(), d.getColor(), d.getIcon(), d.getBudgetLimit(), d.isDefault());
    }

    private ExpenseTransactionDto toTransactionDto(ExpenseTransactionEntity e) {
        ExpenseTransactionDto d = new ExpenseTransactionDto();
        d.setId(e.getId());
        d.setAmount(e.getAmount());
        d.setType(e.getType());
        d.setCategoryId(e.getCategoryId());
        d.setCategoryName(e.getCategoryName());
        d.setDate(e.getDate());
        d.setDescription(e.getDescription());
        d.setSource(e.getSource());
        d.setAccountNumber(e.getAccountNumber());
        d.setEmailMessageId(e.getEmailMessageId());
        d.setCreatedAt(e.getCreatedAt());
        return d;
    }

    private ExpenseTransactionEntity toTransactionEntity(ExpenseTransactionDto d) {
        ExpenseTransactionEntity e = new ExpenseTransactionEntity();
        e.setId(d.getId());
        e.setAmount(d.getAmount());
        e.setType(d.getType());
        e.setCategoryId(d.getCategoryId());
        e.setCategoryName(d.getCategoryName());
        e.setDate(d.getDate());
        e.setDescription(d.getDescription());
        e.setSource(d.getSource());
        e.setAccountNumber(d.getAccountNumber());
        e.setEmailMessageId(d.getEmailMessageId());
        e.setCreatedAt(d.getCreatedAt());
        return e;
    }

    private ExpenseSettingsDto toSettingsDto(ExpenseSettingsEntity e) {
        ExpenseSettingsDto d = new ExpenseSettingsDto();
        d.setEmailAccount(e.getEmailAccount());
        d.setEmailPassword(e.getEmailPassword());
        d.setImapHost(e.getImapHost());
        d.setImapPort(e.getImapPort());
        d.setImapSsl(e.isImapSsl());
        d.setSenderFilter(e.getSenderFilter());
        d.setSubjectFilter(e.getSubjectFilter());
        d.setAutoSyncEnabled(e.isAutoSyncEnabled());
        d.setSyncIntervalMinutes(e.getSyncIntervalMinutes());
        d.setLastSyncTime(e.getLastSyncTime());
        d.setLastSyncStatus(e.getLastSyncStatus());
        d.setLastSyncError(e.getLastSyncError());
        d.setTotalSyncedCount(e.getTotalSyncedCount());
        return d;
    }

    private ExpenseSettingsEntity toSettingsEntity(ExpenseSettingsDto d) {
        ExpenseSettingsEntity e = new ExpenseSettingsEntity();
        e.setId(1L);
        e.setEmailAccount(d.getEmailAccount());
        e.setEmailPassword(d.getEmailPassword());
        e.setImapHost(d.getImapHost());
        e.setImapPort(d.getImapPort());
        e.setImapSsl(d.isImapSsl());
        e.setSenderFilter(d.getSenderFilter());
        e.setSubjectFilter(d.getSubjectFilter());
        e.setAutoSyncEnabled(d.isAutoSyncEnabled());
        e.setSyncIntervalMinutes(d.getSyncIntervalMinutes());
        e.setLastSyncTime(d.getLastSyncTime());
        e.setLastSyncStatus(d.getLastSyncStatus());
        e.setLastSyncError(d.getLastSyncError());
        e.setTotalSyncedCount(d.getTotalSyncedCount());
        return e;
    }
}
