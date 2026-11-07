package com.server.sentinel.model;

import java.util.List;
import java.util.Map;

public class ExpenseOverviewDto {
    private String month; // "YYYY-MM"
    private double totalSpent;
    private double totalIncome;
    private double totalBudget;
    private double remainingBudget;
    private double budgetUsagePercent;
    private List<CategoryProgressDto> categories;
    private Map<String, Double> dailySpending; // "YYYY-MM-DD" -> amount
    private List<ExpenseTransactionDto> recentTransactions;

    public static class CategoryProgressDto {
        private String categoryId;
        private String name;
        private String color;
        private String icon;
        private double spent;
        private double budgetLimit;
        private double percentage;
        private double remaining;
        private int transactionCount;

        public CategoryProgressDto() {}

        public CategoryProgressDto(String categoryId, String name, String color, String icon, double spent, double budgetLimit, int transactionCount) {
            this.categoryId = categoryId;
            this.name = name;
            this.color = color;
            this.icon = icon;
            this.spent = spent;
            this.budgetLimit = budgetLimit;
            this.transactionCount = transactionCount;
            this.remaining = Math.max(0, budgetLimit - spent);
            this.percentage = budgetLimit > 0 ? (spent / budgetLimit) * 100.0 : 0.0;
        }

        public String getCategoryId() { return categoryId; }
        public void setCategoryId(String categoryId) { this.categoryId = categoryId; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getColor() { return color; }
        public void setColor(String color) { this.color = color; }
        public String getIcon() { return icon; }
        public void setIcon(String icon) { this.icon = icon; }
        public double getSpent() { return spent; }
        public void setSpent(double spent) { this.spent = spent; }
        public double getBudgetLimit() { return budgetLimit; }
        public void setBudgetLimit(double budgetLimit) { this.budgetLimit = budgetLimit; }
        public double getPercentage() { return percentage; }
        public void setPercentage(double percentage) { this.percentage = percentage; }
        public double getRemaining() { return remaining; }
        public void setRemaining(double remaining) { this.remaining = remaining; }
        public int getTransactionCount() { return transactionCount; }
        public void setTransactionCount(int transactionCount) { this.transactionCount = transactionCount; }
    }

    public ExpenseOverviewDto() {}

    public String getMonth() { return month; }
    public void setMonth(String month) { this.month = month; }
    public double getTotalSpent() { return totalSpent; }
    public void setTotalSpent(double totalSpent) { this.totalSpent = totalSpent; }
    public double getTotalIncome() { return totalIncome; }
    public void setTotalIncome(double totalIncome) { this.totalIncome = totalIncome; }
    public double getTotalBudget() { return totalBudget; }
    public void setTotalBudget(double totalBudget) { this.totalBudget = totalBudget; }
    public double getRemainingBudget() { return remainingBudget; }
    public void setRemainingBudget(double remainingBudget) { this.remainingBudget = remainingBudget; }
    public double getBudgetUsagePercent() { return budgetUsagePercent; }
    public void setBudgetUsagePercent(double budgetUsagePercent) { this.budgetUsagePercent = budgetUsagePercent; }
    public List<CategoryProgressDto> getCategories() { return categories; }
    public void setCategories(List<CategoryProgressDto> categories) { this.categories = categories; }
    public Map<String, Double> getDailySpending() { return dailySpending; }
    public void setDailySpending(Map<String, Double> dailySpending) { this.dailySpending = dailySpending; }
    public List<ExpenseTransactionDto> getRecentTransactions() { return recentTransactions; }
    public void setRecentTransactions(List<ExpenseTransactionDto> recentTransactions) { this.recentTransactions = recentTransactions; }
}
