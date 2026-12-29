package com.xinxi.ecom.promotion.promotion;

/**
 * Lines a promotion applies to, see domain.md. ALL means every line, CATEGORY only the lines whose
 * categoryId equals {@code scopeCategoryId}.
 */
public enum PromotionScope {

    ALL,
    CATEGORY
}
