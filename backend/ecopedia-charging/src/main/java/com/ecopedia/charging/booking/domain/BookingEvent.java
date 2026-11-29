package com.ecopedia.charging.booking.domain;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

/**
 * Un hecho de una reserva, tal como sale hacia Notificaciones por la cola
 * {@code notifications.dispatch}.
 *
 * <p><b>Lleva ids, no nombres.</b> Reservas no sabe cómo se llama la estación ni el mail del
 * conductor, y no tiene por qué preguntarlo para publicar: quien arma el aviso es Notificaciones,
 * y es ella la que le pide a core lo que necesita para escribirlo. Así una reserva no espera a
 * nadie más que a la base.
 *
 * <p><b>La seña sí viaja</b> (ECO-53): es un dato de la reserva, no de otro componente, y el aviso
 * tiene que decir qué pasó con la plata del conductor.
 *
 * @param eventId la clave de deduplicación. Es fija por reserva y tipo —no un UUID nuevo en cada
 *     envío— justamente para que dos envíos del mismo hecho se reconozcan como el mismo: si el
 *     broker reentrega o alguien publica dos veces, Notificaciones guarda un solo aviso.
 * @param depositAmount la seña cobrada; 0 si no hubo.
 * @param depositRefunded en una cancelación, si la seña se devuelve; {@code null} en los demás.
 * @param cardLastFour la tarjeta a la que se devuelve; {@code null} si no hubo seña.
 * @param depositRefundableUntil hasta cuándo cancelar devolvía la seña; {@code null} si no hubo.
 * @param charging en los avisos de carga iniciada o terminada, los datos de la carga; {@code null} en
 *     los demás.
 */
public record BookingEvent(
        String eventId,
        BookingEventType type,
        Long bookingId,
        Long driverId,
        Long connectorId,
        Instant windowStart,
        Instant windowEnd,
        Instant occurredAt,
        BigDecimal depositAmount,
        Boolean depositRefunded,
        String cardLastFour,
        Instant depositRefundableUntil,
        Integer noShowGraceMinutes,
        ChargingFacts charging) {

    public static BookingEvent confirmed(Booking booking, Instant occurredAt) {
        return of(BookingEventType.BOOKING_CONFIRMED, booking, occurredAt, null);
    }

    /**
     * El cargador encendió. Una reserva tiene una sola carga —la que falla al encender libera la
     * reserva—, así que el {@code eventId} por reserva y tipo sigue siendo único.
     */
    public static BookingEvent chargingStarted(Booking booking, ChargingFacts charging, Instant occurredAt) {
        return withCharging(of(BookingEventType.CHARGING_STARTED, booking, occurredAt, null), charging);
    }

    /** La carga terminó y quedó liquidada. */
    public static BookingEvent chargingCompleted(Booking booking, ChargingFacts charging, Instant occurredAt) {
        return withCharging(of(BookingEventType.CHARGING_COMPLETED, booking, occurredAt, null), charging);
    }

    private static BookingEvent withCharging(BookingEvent event, ChargingFacts charging) {
        return new BookingEvent(
                event.eventId(),
                event.type(),
                event.bookingId(),
                event.driverId(),
                event.connectorId(),
                event.windowStart(),
                event.windowEnd(),
                event.occurredAt(),
                event.depositAmount(),
                event.depositRefunded(),
                event.cardLastFour(),
                event.depositRefundableUntil(),
                event.noShowGraceMinutes(),
                charging);
    }

    public static BookingEvent cancelled(Booking booking, Instant occurredAt) {
        Boolean refunded = booking.getDepositStatus() == DepositStatus.NONE ? null : booking.isDepositRefunded();
        return of(BookingEventType.BOOKING_CANCELLED, booking, occurredAt, refunded);
    }

    /** La seña de una reserva anulada por deuda siempre se devuelve (ECO-62). */
    public static BookingEvent cancelledForDebt(Booking booking, Instant occurredAt) {
        Boolean refunded = booking.getDepositStatus() == DepositStatus.NONE ? null : Boolean.TRUE;
        return of(BookingEventType.BOOKING_CANCELLED_FOR_DEBT, booking, occurredAt, refunded);
    }

    /** La seña de una reserva cuya carga no se pudo iniciar siempre se devuelve (RF13). */
    public static BookingEvent activationFailed(Booking booking, Instant occurredAt) {
        Boolean refunded = booking.getDepositStatus() == DepositStatus.NONE ? null : Boolean.TRUE;
        return of(BookingEventType.BOOKING_ACTIVATION_FAILED, booking, occurredAt, refunded);
    }

    /**
     * @param grace la tolerancia que se cumplió ({@code ecopedia.booking.no-show-grace}): viaja en el
     *     evento para que el aviso diga cuántos minutos fueron sin tenerlos escritos aparte.
     */
    public static BookingEvent noShow(Booking booking, Instant occurredAt, Duration grace) {
        BookingEvent event = of(BookingEventType.BOOKING_NO_SHOW, booking, occurredAt, null);
        return new BookingEvent(
                event.eventId(),
                event.type(),
                event.bookingId(),
                event.driverId(),
                event.connectorId(),
                event.windowStart(),
                event.windowEnd(),
                event.occurredAt(),
                event.depositAmount(),
                event.depositRefunded(),
                event.cardLastFour(),
                event.depositRefundableUntil(),
                (int) grace.toMinutes(),
                null);
    }

    private static BookingEvent of(BookingEventType type, Booking booking, Instant occurredAt, Boolean refunded) {
        return new BookingEvent(
                "booking-" + booking.getId() + "-" + type.name(),
                type,
                booking.getId(),
                booking.getDriverId(),
                booking.getConnectorId(),
                booking.getWindow().start(),
                booking.getWindow().end(),
                occurredAt,
                booking.getDepositAmount(),
                refunded,
                booking.getDepositCardLastFour(),
                booking.getDepositRefundableUntil(),
                null,
                null);
    }
}
