package com.ecopedia.async.notification.domain;

import java.math.BigDecimal;

/**
 * Los datos de un aviso de carga iniciada o terminada, tal como los publica SesionesDeCarga.
 *
 * <p>El motivo y el estado del cobro llegan como texto: son los nombres de {@code SessionStopReason}
 * y {@code ConsumptionPaymentStatus} de {@code ecopedia-charging}. Un valor que este lado no conoce no
 * rompe el aviso: se dice lo que se sabe y se omite el resto. Sin montos, como el resto de los avisos
 * (Manuel, 31/10).
 *
 * @param targetBatteryPercent el porcentaje al que pidió llegar el conductor
 * @param batteryPercent el último porcentaje que informó el cargador; nulo si no lo informó
 * @param kwhDelivered la energía entregada; nula en el aviso de inicio
 * @param stopReason por qué se cerró; nulo en el aviso de inicio
 * @param paymentStatus cómo quedó el cobro; nulo en el aviso de inicio
 */
public record ChargingFacts(
        Integer targetBatteryPercent,
        BigDecimal batteryPercent,
        BigDecimal kwhDelivered,
        String stopReason,
        String paymentStatus) {}
