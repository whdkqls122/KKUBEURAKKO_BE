package com.kkubeurakko.kkubeurakko_be.domain.payments.entity;

import com.kkubeurakko.kkubeurakko_be.domain.orders.entity.Orders;
import com.kkubeurakko.kkubeurakko_be.global.BaseEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "Payments")
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Builder
@Getter
public class Payments extends BaseEntity {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "payments_id")
	private Long id;

	// PortOne 결제 ID. 같은 결제로 주문이 두 번 만들어지지 않도록 unique
	@Column(name = "payment_id", unique = true, length = 100)
	private String paymentId;

	@Column(name = "total_amount", nullable = false)
	private int totalAmount;

	@Column(name = "final_amount", nullable = false)
	private int finalAmount;

	@Column(name = "discount_amount", nullable = false)
	private int discountAmount;

	@Column(name = "transaction_id", nullable = false, length = 50)
	private String transactionId;

	@Column(name = "payments_type", nullable = false, length = 50)
	@Enumerated(EnumType.STRING)
	private PaymentType paymentsType;

	@OneToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "orders_id")
	private Orders order;

}
