package com.server.sentinel.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public class ExpenseCategoryDto {
    private String id;
    private String name;
    private String color;
    private String icon;
    private double budgetLimit;
    private Boolean isDefault = false;

    public ExpenseCategoryDto() {}

    public ExpenseCategoryDto(String id, String name, String color, String icon, double budgetLimit, Boolean isDefault) {
        this.id = id;
        this.name = name;
        this.color = color;
        this.icon = icon;
        this.budgetLimit = budgetLimit;
        this.isDefault = isDefault != null ? isDefault : false;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getColor() {
        return color;
    }

    public void setColor(String color) {
        this.color = color;
    }

    public String getIcon() {
        return icon;
    }

    public void setIcon(String icon) {
        this.icon = icon;
    }

    public double getBudgetLimit() {
        return budgetLimit;
    }

    public void setBudgetLimit(double budgetLimit) {
        this.budgetLimit = budgetLimit;
    }

    public Boolean isDefault() {
        return isDefault != null ? isDefault : false;
    }

    public void setDefault(Boolean aDefault) {
        isDefault = (aDefault != null) ? aDefault : false;
    }
}
