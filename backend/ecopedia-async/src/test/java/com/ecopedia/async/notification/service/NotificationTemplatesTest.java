package com.ecopedia.async.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ecopedia.async.notification.domain.ChargingFacts;
import com.ecopedia.async.notification.domain.NotificationToDispatch;
import com.ecopedia.async.notification.domain.NotificationType;
import com.ecopedia.async.notification.domain.StationInfo;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Los textos de los avisos con seña (ECO-53) y de la incomparecencia (ECO-57), que son los que
 * aprobó Manuel el 31/10. Se comparan enteros a propósito: el aviso es lo que lee el conductor, y
 * una palabra de más o de menos es un cambio que alguien tiene que ver.
 */
class NotificationTemplatesTest {

    private static final NotificationTemplates TEMPLATES =
            new NotificationTemplates(ZoneId.of("America/Argentina/Buenos_Aires"));

    // Sábado 1/11 de 18:00 a 19:00 en Buenos Aires.
    private static final Instant START = Instant.parse("2026-11-01T21:00:00Z");
    private static final Instant END = Instant.parse("2026-11-01T22:00:00Z");
    private static final Instant REFUNDABLE_UNTIL = START.minusSeconds(5 * 3600);
    private static final StationInfo PALERMO = new StationInfo(3L, "Estación Palermo", null, null);

    private static NotificationToDispatch event(
            NotificationType type, String amount, Boolean refunded, String lastFour) {
        return new NotificationToDispatch(
                "booking-1-" + type,
                type,
                5L,
                1L,
                12L,
                START,
                END,
                amount == null ? null : new BigDecimal(amount),
                refunded,
                lastFour,
                amount == null ? null : REFUNDABLE_UNTIL);
    }

    /** Un no-show con la tolerancia que viajó en el evento (o sin ella, como un mensaje viejo). */
    private static NotificationToDispatch noShow(String amount, String lastFour, Integer graceMinutes) {
        return new NotificationToDispatch(
                "booking-1-BOOKING_NO_SHOW",
                NotificationType.BOOKING_NO_SHOW,
                5L,
                1L,
                12L,
                START,
                END,
                amount == null ? null : new BigDecimal(amount),
                null,
                lastFour,
                amount == null ? null : REFUNDABLE_UNTIL,
                null,
                graceMinutes,
                null);
    }

    /** Un aviso de carga de la reserva de las 18 a las 19, con o sin seña. */
    private static NotificationToDispatch charge(NotificationType type, String deposit, ChargingFacts facts) {
        return new NotificationToDispatch(
                "booking-1-" + type,
                type,
                5L,
                1L,
                12L,
                START,
                END,
                deposit == null ? null : new BigDecimal(deposit),
                null,
                null,
                null,
                null,
                null,
                facts);
    }

    private static ChargingFacts ended(String reason, String payment) {
        return new ChargingFacts(80, new BigDecimal("80.4"), new BigDecimal("23.37"), reason, payment);
    }

    @Test
    @DisplayName("Carga iniciada: dónde, y los dos cortes automáticos (el porcentaje elegido y el fin del horario)")
    void chargingStarted() {
        NotificationToDispatch started =
                charge(NotificationType.CHARGING_STARTED, "8000.00", new ChargingFacts(80, null, null, null, null));

        assertThat(TEMPLATES.title(started)).isEqualTo("Tu carga empezó");
        assertThat(TEMPLATES.body(started, PALERMO))
                .isEqualTo("Empezó tu carga en Estación Palermo. Se corta sola al llegar al 80 % o a las 19:00.");
    }

    @Test
    @DisplayName("Carga terminada al llegar al porcentaje, con seña y saldo cobrado: sin montos")
    void chargingCompletedAtTarget() {
        NotificationToDispatch completed =
                charge(NotificationType.CHARGING_COMPLETED, "8000.00", ended("TARGET_REACHED", "CHARGED"));

        assertThat(TEMPLATES.title(completed)).isEqualTo("Tu carga terminó");
        assertThat(TEMPLATES.body(completed, PALERMO))
                .isEqualTo("Tu carga en Estación Palermo llegó al 80 % y se cortó sola. Cargaste 23,4 kWh."
                        + " Descontamos la seña y cobramos el resto a tu tarjeta.");
    }

    @Test
    @DisplayName(
            "Si el auto ya estaba por encima del objetivo, dice el porcentaje real y no habla de energía si no hubo")
    void chargingCutAboveTheTargetWithoutEnergy() {
        NotificationToDispatch completed = charge(
                NotificationType.CHARGING_COMPLETED,
                null,
                new ChargingFacts(
                        1, new BigDecimal("17.00"), new BigDecimal("0.000"), "TARGET_REACHED", "NOT_REQUIRED"));

        assertThat(TEMPLATES.body(completed, PALERMO))
                .isEqualTo("Tu carga en Estación Palermo llegó al 17 % y se cortó sola. No hubo nada que cobrar.");
    }

    @Test
    @DisplayName("Carga terminada por el conductor, sin reserva previa y con el total cobrado")
    void chargingStoppedByTheDriver() {
        NotificationToDispatch completed =
                charge(NotificationType.CHARGING_COMPLETED, null, ended("DRIVER_STOPPED", "CHARGED"));

        assertThat(TEMPLATES.body(completed, PALERMO))
                .isEqualTo("Detuviste tu carga en Estación Palermo. Cargaste 23,4 kWh. La cobramos a tu tarjeta.");
    }

    @Test
    @DisplayName("Carga cortada por el fin del horario, con la seña que cubrió el total")
    void chargingEndedWithTheWindow() {
        NotificationToDispatch completed =
                charge(NotificationType.CHARGING_COMPLETED, "8000.00", ended("WINDOW_ENDED", "NOT_REQUIRED"));

        assertThat(TEMPLATES.body(completed, PALERMO))
                .isEqualTo("Tu carga en Estación Palermo se cortó sola porque terminó tu horario. Cargaste 23,4 kWh."
                        + " La seña cubrió el total, así que no hay otro cobro.");
    }

    @Test
    @DisplayName("Si el cobro quedó como deuda, el aviso de fin no habla del pago: de eso avisa Pagos")
    void chargingCompletedWithDebtLeavesThePaymentToPagos() {
        NotificationToDispatch completed =
                charge(NotificationType.CHARGING_COMPLETED, null, ended("DRIVER_STOPPED", "DEBT_RECORDED"));

        assertThat(TEMPLATES.body(completed, PALERMO))
                .isEqualTo("Detuviste tu carga en Estación Palermo. Cargaste 23,4 kWh.");
    }

    @Test
    @DisplayName("Si Pagos o Tarificación no contestaron al cerrar, dice que el cobro se procesa después")
    void chargingCompletedWithPendingSettlement() {
        NotificationToDispatch completed =
                charge(NotificationType.CHARGING_COMPLETED, null, ended("DRIVER_STOPPED", "PENDING_SETTLEMENT"));

        assertThat(TEMPLATES.body(completed, PALERMO))
                .isEqualTo("Detuviste tu carga en Estación Palermo. Cargaste 23,4 kWh."
                        + " El cobro se procesa en unos minutos.");
    }

    @Test
    @DisplayName(
            "No-show con seña: dice que pasó la tolerancia, que la seña no se devuelve y que puede volver a reservar")
    void noShowWithDeposit() {
        NotificationToDispatch noShow = noShow("8000.00", "4242", 15);

        assertThat(TEMPLATES.title(noShow)).isEqualTo("No te presentaste a tu reserva");
        assertThat(TEMPLATES.body(noShow, PALERMO))
                .isEqualTo("No llegaste a tu reserva en Estación Palermo del domingo 1/11 de 18:00 a 19:00. "
                        + "Pasaron los 15 minutos de tolerancia, así que la cancelamos y la seña no se devuelve. "
                        + "Ya podés hacer otra reserva.");
    }

    @Test
    @DisplayName("ECO-62: anulada por deuda, dice por qué, que la seña se reintegra y qué hacer para volver a reservar")
    void cancelledForDebtWithDeposit() {
        NotificationToDispatch debt = event(NotificationType.BOOKING_CANCELLED_FOR_DEBT, "8000.00", true, "4242");

        assertThat(TEMPLATES.title(debt)).isEqualTo("Anulamos tu reserva");
        assertThat(TEMPLATES.body(debt, PALERMO))
                .isEqualTo("Anulamos tu reserva en Estación Palermo del domingo 1/11 de 18:00 a 19:00 porque no "
                        + "pudimos cobrar tu última carga. Te reintegramos la seña. Pagá el saldo desde Medios de "
                        + "pago para volver a reservar.");
    }

    @Test
    @DisplayName("ECO-62: anulada por deuda sin seña, no habla de una seña que no hubo")
    void cancelledForDebtWithoutDeposit() {
        NotificationToDispatch debt = event(NotificationType.BOOKING_CANCELLED_FOR_DEBT, null, null, null);

        assertThat(TEMPLATES.body(debt, PALERMO))
                .isEqualTo("Anulamos tu reserva en Estación Palermo del domingo 1/11 de 18:00 a 19:00 porque no "
                        + "pudimos cobrar tu última carga. Pagá el saldo desde Medios de pago para volver a reservar.");
    }

    @Test
    @DisplayName(
            "DEF-25: la carga que no se pudo iniciar no dice \"Cancelaste\": dice qué pasó con la seña y qué hacer")
    void activationFailedWithDeposit() {
        NotificationToDispatch failed = event(NotificationType.BOOKING_ACTIVATION_FAILED, "8000.00", true, "4242");

        assertThat(TEMPLATES.title(failed)).isEqualTo("No pudimos iniciar tu carga");
        assertThat(TEMPLATES.body(failed, PALERMO))
                .isEqualTo("No pudimos iniciar la carga de tu reserva en Estación Palermo del domingo 1/11 de 18:00 "
                        + "a 19:00. Te reintegramos la seña. Podés reservar otro horario o elegir otra estación.")
                .doesNotContain("Cancelaste");
    }

    @Test
    @DisplayName("DEF-25: sin seña, el aviso de la carga que no se pudo iniciar no habla de una seña que no hubo")
    void activationFailedWithoutDeposit() {
        NotificationToDispatch failed = event(NotificationType.BOOKING_ACTIVATION_FAILED, null, null, null);

        assertThat(TEMPLATES.body(failed, PALERMO))
                .isEqualTo("No pudimos iniciar la carga de tu reserva en Estación Palermo del domingo 1/11 de 18:00 "
                        + "a 19:00. Podés reservar otro horario o elegir otra estación.");
    }

    @Test
    @DisplayName("No-show sin seña: no habla de una seña que no hubo")
    void noShowWithoutDeposit() {
        // 20 y no 15: el número sale del evento, no de un texto escrito en el aviso.
        NotificationToDispatch noShow = noShow(null, null, 20);

        assertThat(TEMPLATES.body(noShow, PALERMO))
                .isEqualTo("No llegaste a tu reserva en Estación Palermo del domingo 1/11 de 18:00 a 19:00. "
                        + "Pasaron los 20 minutos de tolerancia, así que la cancelamos. Ya podés hacer otra reserva.");
    }

    @Test
    @DisplayName("No-show de un mensaje sin la tolerancia (anterior al 28/11 o del outbox): lo dice sin el número")
    void noShowWithoutTheGraceInTheEvent() {
        assertThat(TEMPLATES.body(noShow(null, null, null), PALERMO))
                .contains("Pasó el tiempo de tolerancia, así que la cancelamos.");
    }

    @Test
    @DisplayName("Cancelación a tiempo: le reintegramos la seña, sin el monto")
    void cancelledInTime() {
        NotificationToDispatch cancelled = event(NotificationType.BOOKING_CANCELLED, "8000.00", true, "4242");

        assertThat(TEMPLATES.body(cancelled, PALERMO))
                .isEqualTo("Cancelaste tu reserva en Estación Palermo del domingo 1/11 de 18:00 a 19:00. "
                        + "Te reintegramos la seña.");
    }

    @Test
    @DisplayName("Cancelación tardía: el plazo sale del evento, no está escrito en el texto")
    void cancelledLate() {
        NotificationToDispatch cancelled = event(NotificationType.BOOKING_CANCELLED, "8000.50", false, "4242");

        assertThat(TEMPLATES.body(cancelled, PALERMO))
                .isEqualTo("Cancelaste tu reserva en Estación Palermo del domingo 1/11 de 18:00 a 19:00. "
                        + "Como faltaban menos de 5 horas para el inicio, la seña no se devuelve.");
    }

    @Test
    @DisplayName("Cancelación sin seña, o un mensaje de antes de ECO-53: el texto de siempre")
    void cancelledWithoutDeposit() {
        NotificationToDispatch cancelled = event(NotificationType.BOOKING_CANCELLED, null, null, null);

        assertThat(TEMPLATES.body(cancelled, PALERMO))
                .isEqualTo("Cancelaste tu reserva en Estación Palermo del domingo 1/11 de 18:00 a 19:00. "
                        + "El horario quedó libre.");
    }

    @Test
    @DisplayName("La confirmación no menciona la seña aunque la haya")
    void confirmedDoesNotMentionTheDeposit() {
        NotificationToDispatch confirmed = event(NotificationType.BOOKING_CONFIRMED, "8000.00", null, "4242");

        assertThat(TEMPLATES.body(confirmed, PALERMO))
                .isEqualTo("Tu reserva en Estación Palermo está confirmada para el domingo 1/11 de 18:00 a 19:00.");
    }

    @Test
    @DisplayName("Un aviso con nombre y dirección enormes entra igual en la columna")
    void longBodiesFitTheColumn() {
        StationInfo huge = new StationInfo(3L, "E".repeat(200), "D".repeat(300), "CCS2");
        NotificationToDispatch noShow = event(NotificationType.BOOKING_NO_SHOW, "8000", null, "4242");

        String body = TEMPLATES.body(noShow, huge);

        assertThat(body).hasSizeLessThanOrEqualTo(NotificationTemplates.MAX_BODY);
        assertThat(body).doesNotContain("DDDD");
    }

    @Test
    @DisplayName(
            "Cubre ramas de cancelación con seña sin flags, plazo 1 hora, sin plazo, dirección en blanco y estación nula")
    void extraTemplateBranches() {
        NotificationToDispatch cancelledNullRefunded =
                event(NotificationType.BOOKING_CANCELLED, "8000.00", null, "4242");
        assertThat(TEMPLATES.body(cancelledNullRefunded, null))
                .contains("del conector 12")
                .contains("El horario quedó libre.");

        NotificationToDispatch cancelledOneHour = new NotificationToDispatch(
                "b-1h",
                NotificationType.BOOKING_CANCELLED,
                5L,
                1L,
                12L,
                START,
                END,
                new BigDecimal("8000.00"),
                false,
                "4242",
                START.minusSeconds(3600));
        StationInfo blankAddress = new StationInfo(3L, "Estación Sur", "   ", "TYPE_2");
        assertThat(TEMPLATES.body(cancelledOneHour, blankAddress))
                .contains("Estación Sur, conector TYPE_2")
                .contains("menos de 1 hora");

        NotificationToDispatch cancelledNullDeadline = new NotificationToDispatch(
                "b-nd",
                NotificationType.BOOKING_CANCELLED,
                5L,
                1L,
                12L,
                START,
                END,
                new BigDecimal("8000.00"),
                false,
                "4242",
                null);
        assertThat(TEMPLATES.body(cancelledNullDeadline, PALERMO)).contains("el plazo de devolución");

        StationInfo hugeNameOnly = new StationInfo(3L, "X".repeat(600), null, null);
        String truncated = TEMPLATES.body(cancelledNullRefunded, hugeNameOnly);
        assertThat(truncated).hasSize(NotificationTemplates.MAX_BODY).endsWith("…");
    }
}
