package com.server.sentinel.controller;

import com.server.sentinel.model.ExpenseCategoryDto;
import com.server.sentinel.model.ExpenseOverviewDto;
import com.server.sentinel.model.ExpenseSettingsDto;
import com.server.sentinel.model.ExpenseTransactionDto;
import com.server.sentinel.service.ExpenseService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

@RestController
@RequestMapping("/api/expenses")
@CrossOrigin(origins = "*")
public class ExpenseController {

    private final ExpenseService expenseService;

    public ExpenseController(ExpenseService expenseService) {
        this.expenseService = expenseService;
    }

    /**
     * Lay tong quan chi tieu, tien do han muc tung muc, thong ke theo ngay
     * GET /api/expenses/overview?month=YYYY-MM
     */
    @GetMapping("/overview")
    public ResponseEntity<ExpenseOverviewDto> getOverview(@RequestParam(required = false) String month) {
        return ResponseEntity.ok(expenseService.getOverview(month));
    }

    /**
     * Lay danh sach giao dich
     * GET /api/expenses/transactions?month=YYYY-MM&categoryId=...&search=...
     */
    @GetMapping("/transactions")
    public ResponseEntity<List<ExpenseTransactionDto>> getTransactions(
            @RequestParam(required = false) String month,
            @RequestParam(required = false) String categoryId,
            @RequestParam(required = false) String search) {
        return ResponseEntity.ok(expenseService.getTransactions(month, categoryId, search));
    }

    /**
     * Them giao dich moi (thu cong)
     * POST /api/expenses/transactions
     */
    @PostMapping("/transactions")
    public ResponseEntity<?> createTransaction(@RequestBody ExpenseTransactionDto dto) {
        if (dto.getAmount() <= 0) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", "Số tiền phải lớn hơn 0."));
        }
        if (dto.getDescription() == null || dto.getDescription().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", "Nội dung giao dịch không được để trống."));
        }

        ExpenseTransactionDto created = expenseService.createTransaction(dto);
        return ResponseEntity.ok(Map.of(
                "status", "success",
                "message", "Đã thêm giao dịch thành công.",
                "transaction", created
        ));
    }

    /**
     * Cap nhat giao dich
     * PUT /api/expenses/transactions/{id}
     */
    @PutMapping("/transactions/{id}")
    public ResponseEntity<?> updateTransaction(@PathVariable String id, @RequestBody ExpenseTransactionDto dto) {
        try {
            ExpenseTransactionDto updated = expenseService.updateTransaction(id, dto);
            return ResponseEntity.ok(Map.of(
                    "status", "success",
                    "message", "Đã cập nhật giao dịch.",
                    "transaction", updated
            ));
        } catch (NoSuchElementException e) {
            return ResponseEntity.status(404).body(Map.of("status", "error", "message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", e.getMessage()));
        }
    }

    /**
     * Xoa giao dich
     * DELETE /api/expenses/transactions/{id}
     */
    @DeleteMapping("/transactions/{id}")
    public ResponseEntity<?> deleteTransaction(@PathVariable String id) {
        boolean deleted = expenseService.deleteTransaction(id);
        if (deleted) {
            return ResponseEntity.ok(Map.of("status", "success", "message", "Đã xóa giao dịch thành công."));
        } else {
            return ResponseEntity.status(404).body(Map.of("status", "error", "message", "Không tìm thấy giao dịch cần xóa."));
        }
    }

    /**
     * Lay danh sach danh muc chi tieu & han muc
     * GET /api/expenses/categories
     */
    @GetMapping("/categories")
    public ResponseEntity<List<ExpenseCategoryDto>> getCategories() {
        return ResponseEntity.ok(expenseService.getAllCategories());
    }

    /**
     * Tao hoac cap nhat danh muc chi tieu & han muc
     * POST /api/expenses/categories
     */
    @PostMapping("/categories")
    public ResponseEntity<?> saveCategory(@RequestBody ExpenseCategoryDto dto) {
        if (dto.getName() == null || dto.getName().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", "Tên danh mục không được để trống."));
        }
        ExpenseCategoryDto saved = expenseService.saveCategory(dto);
        return ResponseEntity.ok(Map.of(
                "status", "success",
                "message", "Đã lưu danh mục thành công.",
                "category", saved
        ));
    }

    /**
     * Cap nhat danh muc & han muc
     * PUT /api/expenses/categories/{id}
     */
    @PutMapping("/categories/{id}")
    public ResponseEntity<?> updateCategory(@PathVariable String id, @RequestBody ExpenseCategoryDto dto) {
        dto.setId(id);
        ExpenseCategoryDto saved = expenseService.saveCategory(dto);
        return ResponseEntity.ok(Map.of(
                "status", "success",
                "message", "Đã cập nhật danh mục thành công.",
                "category", saved
        ));
    }

    /**
     * Xoa danh muc
     * DELETE /api/expenses/categories/{id}
     */
    @DeleteMapping("/categories/{id}")
    public ResponseEntity<?> deleteCategory(@PathVariable String id) {
        boolean deleted = expenseService.deleteCategory(id);
        if (deleted) {
            return ResponseEntity.ok(Map.of("status", "success", "message", "Đã xóa danh mục thành công."));
        } else {
            return ResponseEntity.status(404).body(Map.of("status", "error", "message", "Không tìm thấy danh mục cần xóa."));
        }
    }

    /**
     * Lay cau hinh doc mail MB Bank
     * GET /api/expenses/settings
     */
    @GetMapping("/settings")
    public ResponseEntity<ExpenseSettingsDto> getSettings() {
        return ResponseEntity.ok(expenseService.getSettings());
    }

    /**
     * Cap nhat cau hinh doc mail MB Bank
     * POST /api/expenses/settings
     */
    @PostMapping("/settings")
    public ResponseEntity<?> updateSettings(@RequestBody ExpenseSettingsDto dto) {
        ExpenseSettingsDto updated = expenseService.updateSettings(dto);
        return ResponseEntity.ok(Map.of(
                "status", "success",
                "message", "Đã cập nhật cấu hình email MB Bank thành công.",
                "settings", updated
        ));
    }

    /**
     * Kiem tra ket noi IMAP den tai khoan email
     * POST /api/expenses/test-mail
     */
    @PostMapping("/test-mail")
    public ResponseEntity<?> testMailConnection() {
        try {
            boolean ok = expenseService.testEmailConnection();
            if (ok) {
                return ResponseEntity.ok(Map.of("status", "success", "message", "Kết nối đến tài khoản email thành công!"));
            } else {
                return ResponseEntity.badRequest().body(Map.of("status", "error", "message", "Không thể kết nối đến máy chủ email."));
            }
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", "Lỗi kiểm tra kết nối: " + e.getMessage()));
        }
    }

    /**
     * Kich hoat dong bo email MB Bank ngay lap tuc
     * POST /api/expenses/sync-mail
     */
    @PostMapping("/sync-mail")
    public ResponseEntity<?> syncMail() {
        Map<String, Object> result = expenseService.syncMbBankEmails();
        if ("success".equals(result.get("status"))) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.badRequest().body(result);
        }
    }
}
