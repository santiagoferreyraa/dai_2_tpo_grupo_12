package com.ecopedia.charging.booking.domain;

import java.math.BigDecimal;

/**
 * Los datos de la carga que viajan en un aviso de carga iniciada o terminada.
 *
 * <p>El motivo del corte y el estado del cobro van como texto, igual que el tipo del evento: son
 * parte del contrato con Notificaciones, y así Reservas no depende de los enums de SesionesDeCarga.
 *
 * <p>Sin montos, como el resto de los avisos (Manuel, 31/10): el detalle del cobro está en la
 * pantalla de la carga.
 *
 * @param targetBatteryPercent el porcentaje al que pidió llegar el conductor
 * @param batteryPercent el último porcentaje que informó el cargador; nulo al empezar o si no lo informó
 * @param kwhDelivered la energía entregada; nula al empezar
 * @param stopReason por qué se cerró ({@code SessionStopReason}); nulo al empezar
 * @param paymentStatus cómo quedó el cobro ({@code ConsumptionPaymentStatus}); nulo al empezar
 */
public record ChargingFacts(
        Integer targetBatteryPercent,
        BigDecimal batteryPercent,
        BigDecimal kwhDelivered,
        String stopReason,
        String paymentStatus) {

    public static ChargingFacts started(int targetBatteryPercent) {
        return new ChargingFacts(targetBatteryPercent, null, null, null, null);
    }
}
