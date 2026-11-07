package com.server.sentinel.service;

import com.server.sentinel.model.ExpenseTransactionDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MbBankEmailParser {

    private static final Logger log = LoggerFactory.getLogger(MbBankEmailParser.class);

    // Date patterns
    private static final List<DateTimeFormatter> DATE_FORMATTERS = Arrays.asList(
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"),
            DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"),
            DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy")
    );

    /**
     * Parse noi dung email MB Bank thanh doi tuong ExpenseTransactionDto
     */
    public static Optional<ExpenseTransactionDto> parseEmail(String subject, String bodyText, Date messageReceivedDate, String messageId) {
        if (bodyText == null || bodyText.trim().isEmpty()) {
            return Optional.empty();
        }

        // Chuan hoa text: loai bo the html neu co
        String cleanText = stripHtml(bodyText);

        // Tim so tai khoan
        String accountNumber = extractAccountNumber(cleanText);

        // Tim so tien va loai giao dich
        Double amount = null;
        String type = "EXPENSE"; // Mac dinh la chi tieu

        // Pattern tim so tien giao dich trong email MB Bank
        // Vi du: So tien giao dich: - 50,000 VND | So tien: +100,000 VND | Phat sinh: -35.000 VND | Amount: -50,000
        Pattern amountPattern = Pattern.compile(
                "(?:S[oố]\\s*ti[eề]n(?:\\s*giao\\s*d[iị]ch)?|Ph[aá]t\\s*sinh|Amount|Giao\\s*d[iị]ch)[\\s:]*([+-]?)\\s*([0-9\\.,]+)\\s*(?:VND|VNĐ|d|đ)?",
                Pattern.CASE_INSENSITIVE
        );
        Matcher amountMatcher = amountPattern.matcher(cleanText);
        if (amountMatcher.find()) {
            String sign = amountMatcher.group(1);
            String rawNumber = amountMatcher.group(2).replaceAll("[^0-9]", "");
            if (!rawNumber.isEmpty()) {
                amount = Double.parseDouble(rawNumber);
                if ("+".equals(sign)) {
                    type = "INCOME";
                } else if ("-".equals(sign)) {
                    type = "EXPENSE";
                }
            }
        }

        // Neu khong tim duoc bang label "So tien", tim bat ky dong nao chua "- 50,000 VND" hoac "+ 500,000 VND"
        if (amount == null) {
            Pattern fallbackPattern = Pattern.compile("([+-])\\s*([0-9]{1,3}(?:[\\.,][0-9]{3})+|[0-9]{4,})\\s*(?:VND|VNĐ|d|đ)", Pattern.CASE_INSENSITIVE);
            Matcher fallbackMatcher = fallbackPattern.matcher(cleanText);
            if (fallbackMatcher.find()) {
                String sign = fallbackMatcher.group(1);
                String rawNumber = fallbackMatcher.group(2).replaceAll("[^0-9]", "");
                if (!rawNumber.isEmpty()) {
                    amount = Double.parseDouble(rawNumber);
                    type = "+".equals(sign) ? "INCOME" : "EXPENSE";
                }
            }
        }

        // Neu van khong tim duoc amount, khong phai giao dich bien dong so du
        if (amount == null || amount <= 0) {
            return Optional.empty();
        }

        // Kiem tra tu khoa ghi no / ghi co
        String lowerClean = cleanText.toLowerCase();
        if (lowerClean.contains("ghi co") || lowerClean.contains("ghi có") || lowerClean.contains("nhan tien") || lowerClean.contains("nhận tiền")) {
            type = "INCOME";
        } else if (lowerClean.contains("ghi no") || lowerClean.contains("ghi nợ") || lowerClean.contains("thanh toan") || lowerClean.contains("chuyen tien")) {
            type = "EXPENSE";
        }

        // Tim thoi gian giao dich
        String dateStr = extractDateTime(cleanText, messageReceivedDate);

        // Tim noi dung mo ta
        String description = extractDescription(cleanText);
        if (description == null || description.trim().isEmpty()) {
            description = (subject != null && !subject.isEmpty()) ? subject : "Giao dịch MB Bank";
        }

        ExpenseTransactionDto dto = new ExpenseTransactionDto();
        dto.setId(UUID.randomUUID().toString());
        dto.setAmount(amount);
        dto.setType(type);
        dto.setDate(dateStr);
        dto.setDescription(description);
        dto.setSource("MBBANK_EMAIL");
        dto.setAccountNumber(accountNumber);
        dto.setEmailMessageId(messageId);
        dto.setCreatedAt(System.currentTimeMillis());

        return Optional.of(dto);
    }

    private static String extractAccountNumber(String text) {
        Pattern p = Pattern.compile("(?:T[aà]i\\s*kho[aả]n|S[oố]\\s*TK|Account(?:\\s*No)?)[\\s:]*([0-9xX\\*]{6,20})", Pattern.CASE_INSENSITIVE);
        Matcher m = p.matcher(text);
        if (m.find()) {
            return m.group(1).trim();
        }
        return "";
    }

    private static String extractDateTime(String text, Date fallbackDate) {
        Pattern p = Pattern.compile(
                "(?:Th[oờ]i\\s*gian(?:\\s*giao\\s*d[iị]ch)?|Ng[aà]y\\s*GD|Date|Time)[\\s:]*([0-9]{1,2}[/-][0-9]{1,2}[/-][0-9]{2,4}(?:\\s+[0-9]{1,2}:[0-9]{1,2}(?::[0-9]{1,2})?)?)",
                Pattern.CASE_INSENSITIVE
        );
        Matcher m = p.matcher(text);
        if (m.find()) {
            String rawDate = m.group(1).trim();
            for (DateTimeFormatter fmt : DATE_FORMATTERS) {
                try {
                    LocalDateTime dt = LocalDateTime.parse(rawDate, fmt);
                    return dt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
                } catch (Exception ignored) {
                }
            }
        }

        if (fallbackDate != null) {
            LocalDateTime dt = LocalDateTime.ofInstant(fallbackDate.toInstant(), ZoneId.systemDefault());
            return dt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        }

        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }

    private static String extractDescription(String text) {
        Pattern p = Pattern.compile(
                "(?:N[oộ]i\\s*dung(?:\\s*giao\\s*d[iị]ch)?|L[yý]\\s*do|Di[eễ]n\\s*gi[aả]i|Description|Remarks)[\\s:]*([^\r\n]{3,200})",
                Pattern.CASE_INSENSITIVE
        );
        Matcher m = p.matcher(text);
        if (m.find()) {
            return m.group(1).trim();
        }
        return "";
    }

    public static String categorizeTransaction(String description, List<com.server.sentinel.model.ExpenseCategoryDto> categories) {
        if (description == null) return "other";
        String normalized = removeAccents(description.toLowerCase());

        // Rule an uong
        if (matchesKeywords(normalized, "an", "com", "pho", "coffee", "cafe", "highlands", "phuc long", "starbucks", "food", "grabfood", "shopeefood", "baemin", "bun", "banh mi", "tra sua", "lau", "nuong", "nha hang", "kfc", "lotteria", "jollibee", "pizza", "do an")) {
            return findCategoryByKeyword(categories, "food", "an", "uong");
        }

        // Rule mua sam
        if (matchesKeywords(normalized, "shopee", "lazada", "tiki", "tiktok", "sieu thi", "winmart", "circle k", "coopmart", "bach hoa xanh", "store", "shop", "quan ao", "giay", "uniqlo", "zara", "mua sam")) {
            return findCategoryByKeyword(categories, "shopping", "mua", "sam");
        }

        // Rule di chuyen
        if (matchesKeywords(normalized, "grab", "be", "gojek", "xang", "petrol", "ve xe", "ve tau", "may bay", "taxi", "mai linh", "vietjet", "vietnam airlines")) {
            return findCategoryByKeyword(categories, "transport", "di", "chuyen");
        }

        // Rule nha cua, dien nuoc, hoa don
        if (matchesKeywords(normalized, "dien", "nuoc", "internet", "viettel", "vnpt", "fpt", "hoc phi", "tien nha", "phi quan ly", "chung cu", "hoa don", "bill")) {
            return findCategoryByKeyword(categories, "housing", "nha", "hoa don");
        }

        // Rule giai tri
        if (matchesKeywords(normalized, "netflix", "spotify", "steam", "cgv", "rap", "game", "youtube", "giai tri", "bida", "karaoke")) {
            return findCategoryByKeyword(categories, "entertainment", "giai", "tri");
        }

        // Rule suc khoe
        if (matchesKeywords(normalized, "thuoc", "pharmacity", "long chau", "benh vien", "kham", "nha khoa", "suc khoe", "bac si")) {
            return findCategoryByKeyword(categories, "health", "suc", "khoe");
        }

        return findCategoryByKeyword(categories, "other", "khac");
    }

    private static boolean matchesKeywords(String text, String... keywords) {
        for (String kw : keywords) {
            if (text.contains(kw)) {
                return true;
            }
        }
        return false;
    }

    private static String findCategoryByKeyword(List<com.server.sentinel.model.ExpenseCategoryDto> categories, String defaultId, String... nameKeywords) {
        if (categories == null || categories.isEmpty()) return defaultId;
        for (com.server.sentinel.model.ExpenseCategoryDto cat : categories) {
            if (cat.getId().equalsIgnoreCase(defaultId)) return cat.getId();
            String normName = removeAccents(cat.getName().toLowerCase());
            for (String kw : nameKeywords) {
                if (normName.contains(kw)) {
                    return cat.getId();
                }
            }
        }
        return categories.get(0).getId();
    }

    public static String removeAccents(String src) {
        if (src == null) return "";
        String normalized = Normalizer.normalize(src, Normalizer.Form.NFD);
        Pattern pattern = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
        return pattern.matcher(normalized).replaceAll("").replace('đ', 'd').replace('Đ', 'D');
    }

    private static String stripHtml(String html) {
        if (html == null) return "";
        // Thay <br> bang newline
        String withBreaks = html.replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</p>", "\n")
                .replaceAll("(?i)</tr>", "\n")
                .replaceAll("(?i)</td>", " ");
        // Loai bo tat ca tag HTML con lai
        return withBreaks.replaceAll("<[^>]*>", "").replaceAll("&nbsp;", " ").trim();
    }
}
