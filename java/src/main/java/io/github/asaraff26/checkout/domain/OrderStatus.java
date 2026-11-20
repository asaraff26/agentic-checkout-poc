package io.github.asaraff26.checkout.domain;

/** FAILED = stopped before any money moved. REFUNDED = failed after the charge and compensated. */
public enum OrderStatus { DRAFT, CONFIRMED, IN_REVIEW, DECLINED, FAILED, REFUNDED }
