package com.ecopedia.async.notification.service;

import com.ecopedia.async.notification.domain.ChargingFacts;
import com.ecopedia.async.notification.domain.DebtFacts;
import com.ecopedia.async.notification.domain.NotificationToDispatch;
import com.ecopedia.async.notification.domain.NotificationType;
import com.ecopedia.async.notification.domain.StationInfo;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * El texto de cada aviso: un título corto y una frase que dice dónde y cuándo.
 *
 * <p>Las horas se escriben en la zona del conductor y no en UTC, que es como viajan: "de 13:00 a
 * 14:00" en UTC es "de 10:00 a 11:00" en Buenos Aires, y un aviso con la hora corrida tres horas es
 * peor que ningún aviso.
 *
 * <p>Si core no contestó ({@code station} nulo), el aviso nombra el conector en vez de la estación.
 * Dice menos, pero no dice nada falso.
 *
 * <p><b>Cuando hay seña, el aviso dice qué pasó con ella, sin el monto</b> (ECO-53, ECO-57): "te la
 * reintegramos" o "no se devuelve". El monto está en la reserva, y Manuel pidió el 31/10 que los avisos
 * no lo repitan. El plazo de devolución no está escrito acá: sale del
 * propio evento ({@code depositRefundableUntil}), así que cambiarlo en Reservas no deja el aviso mintiendo.
 */
class NotificationTemplates {

    /** El conector entre dónde y cuándo: "Tu reserva en X del lunes 1/12 de 18:00 a 19:00". */
    private static final String OF_DAY = " del ";

    private static final long SECONDS_PER_MINUTE = 60;

    private static final Locale SPANISH = Locale.forLanguageTag("es-AR");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE d/MM", SPANISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", SPANISH);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM", SPANISH);

    /** El largo de la columna {@code notifications.body}. */
    static final int MAX_BODY = 500;

    private final ZoneId zone;

    NotificationTemplates(ZoneId zone) {
        this.zone = zone;
    }

    String title(NotificationToDispatch request) {
        return switch (request.type()) {
            case BOOKING_CONFIRMED -> "Reserva confirmada";
            case BOOKING_CANCELLED -> "Reserva cancelada";
            case BOOKING_NO_SHOW -> "No te presentaste a tu reserva";
            case BOOKING_CANCELLED_FOR_DEBT -> "Anulamos tu reserva";
            case BOOKING_ACTIVATION_FAILED -> "No pudimos iniciar tu carga";
            case CHARGING_STARTED -> "Tu carga empezó";
            case CHARGING_COMPLETED -> "Tu carga terminó";
            case DEBT_RECORDED -> "No pudimos cobrar tu carga";
            case DEBT_RETRY_FAILED -> "No pudimos cobrar tu carga" + attemptOf(request);
            case DEBT_DEFAULTED -> "Tu cuenta tiene un pago vencido";
            case DEBT_SETTLED -> "Pago recibido";
        };
    }

    /**
     * El cuerpo, que entra siempre en la columna ({@value #MAX_BODY} caracteres). Si con la dirección
     * no entra, va sin ella; y si ni así, se corta. Un aviso que no se puede guardar vuelve a la cola
     * una y otra vez hasta la DLQ, y el conductor no se entera de nada: mejor uno más corto.
     */
    String body(NotificationToDispatch request, StationInfo station) {
        if (request.debt() != null) {
            return debtBody(request, request.debt());
        }
        String full = compose(request, where(request, station, true));
        if (full.length() <= MAX_BODY) {
            return full;
        }
        String shorter = compose(request, where(request, station, false));
        return shorter.length() <= MAX_BODY ? shorter : shorter.substring(0, MAX_BODY - 1) + "…";
    }

    private String compose(NotificationToDispatch request, String where) {
        String when = when(request);
        return switch (request.type()) {
            case BOOKING_CONFIRMED -> "Tu reserva " + where + " está confirmada para el " + when + ".";
            case BOOKING_CANCELLED ->
                "Cancelaste tu reserva " + where + OF_DAY + when + ". " + cancelledDeposit(request);
            case BOOKING_NO_SHOW ->
                "No llegaste a tu reserva " + where + OF_DAY + when
                        + ". " + graceElapsed(request) + ", así que la cancelamos"
                        + (request.hasDeposit() ? " y la seña no se devuelve" : "")
                        + ". Ya podés hacer otra reserva.";
            case BOOKING_CANCELLED_FOR_DEBT ->
                "Anulamos tu reserva " + where + OF_DAY + when + " porque no pudimos cobrar tu última carga."
                        + (request.hasDeposit() ? " Te reintegramos la seña." : "")
                        + " Pagá el saldo desde Medios de pago para volver a reservar.";
            // Dice qué hacer, no qué falló por detrás (Manuel, 02/11 y 25/11).
            case BOOKING_ACTIVATION_FAILED ->
                "No pudimos iniciar la carga de tu reserva " + where + OF_DAY + when + "."
                        + (request.hasDeposit() ? " Te reintegramos la seña." : "")
                        + " Podés reservar otro horario o elegir otra estación.";
            case CHARGING_STARTED -> "Empezó tu carga " + where + "." + automaticCutoff(request);
            case CHARGING_COMPLETED -> chargingCompleted(request, where);
            case DEBT_RECORDED, DEBT_RETRY_FAILED, DEBT_DEFAULTED, DEBT_SETTLED ->
                throw new IllegalArgumentException("Un aviso de deuda sin los datos de la deuda: " + request.eventId());
        };
    }

    /**
     * Los avisos de una deuda (ECO-62): no son de ninguna reserva, así que no dicen dónde ni a qué hora,
     * sino de qué carga. Sin el monto, como los de la seña (Manuel, 31/10): está en Medios de pago.
     */
    private String debtBody(NotificationToDispatch request, DebtFacts debt) {
        String charge = "la carga del " + DATE.format(debt.incurredAt().atZone(zone));
        return switch (request.type()) {
            case DEBT_RECORDED ->
                "No pudimos cobrar " + charge + ". Lo vamos a reintentar " + untilNextAttempt(debt)
                        + ". Hasta que se pague, no podés reservar ni cargar.";
            case DEBT_RETRY_FAILED ->
                "Volvimos a intentar cobrar " + charge + " y no se pudo. El próximo intento es "
                        + untilNextAttempt(debt) + ". Podés pagarla ahora desde Medios de pago.";
            case DEBT_DEFAULTED ->
                "Hicimos el último intento" + attemptOf(request) + " y no pudimos cobrar " + charge
                        + ". Si tenías reservas, las anulamos y te devolvimos sus señas."
                        + " Para volver a reservar, pagala desde Medios de pago.";
            case DEBT_SETTLED -> "Cobramos " + charge + ". Ya podés volver a reservar.";
            case BOOKING_CONFIRMED,
                    BOOKING_CANCELLED,
                    BOOKING_NO_SHOW,
                    BOOKING_CANCELLED_FOR_DEBT,
                    BOOKING_ACTIVATION_FAILED,
                    CHARGING_STARTED,
                    CHARGING_COMPLETED ->
                throw new IllegalArgumentException("Un aviso de reserva con datos de deuda: " + request.eventId());
        };
    }

    /**
     * " Se corta sola al llegar al 80 % o a las 19:00." El porcentaje es el que eligió el conductor y la
     * hora, el fin de su ventana: los dos cortes de RF12. Sin los datos, no se dice nada.
     */
    private String automaticCutoff(NotificationToDispatch request) {
        ChargingFacts charging = request.charging();
        Integer target = charging == null ? null : charging.targetBatteryPercent();
        String at = request.windowEnd() == null
                ? null
                : TIME.format(request.windowEnd().atZone(zone));
        if (target != null && at != null) {
            return " Se corta sola al llegar al " + target + " % o a las " + at + ".";
        }
        if (at != null) {
            return " Se corta sola a las " + at + ".";
        }
        return "";
    }

    /**
     * Cómo terminó, cuánto cargó y qué pasó con el cobro, sin el monto (Manuel, 31/10): está en la
     * pantalla de la carga. Si el cobro falló no se dice nada del pago, porque de eso avisa Pagos con su
     * propio aviso de deuda, y dos avisos sobre lo mismo confunden.
     */
    private static String chargingCompleted(NotificationToDispatch request, String where) {
        ChargingFacts charging = request.charging();
        if (charging == null) {
            return "Terminó tu carga " + where + ".";
        }
        return howItEnded(charging, where) + energy(charging) + payment(request, charging);
    }

    private static String howItEnded(ChargingFacts charging, String where) {
        String reason = charging.stopReason() == null ? "" : charging.stopReason();
        return switch (reason) {
            case "DRIVER_STOPPED" -> "Detuviste tu carga " + where + ".";
            case "TARGET_REACHED" -> {
                // Lo que informó el cargador, si lo informó: el auto pudo llegar ya por encima del objetivo.
                Integer percent = charging.batteryPercent() != null
                        ? Integer.valueOf(charging.batteryPercent().intValue())
                        : charging.targetBatteryPercent();
                yield percent == null
                        ? "Tu carga " + where + " llegó al porcentaje que elegiste y se cortó sola."
                        : "Tu carga " + where + " llegó al " + percent + " % y se cortó sola.";
            }
            case "WINDOW_ENDED" -> "Tu carga " + where + " se cortó sola porque terminó tu horario.";
            default -> "Terminó tu carga " + where + ".";
        };
    }

    /** " Cargaste 23,4 kWh.", con la coma decimal de acá. Sin energía entregada no se dice nada. */
    private static String energy(ChargingFacts charging) {
        BigDecimal kwh = charging.kwhDelivered();
        if (kwh == null || kwh.setScale(1, RoundingMode.HALF_UP).signum() == 0) {
            return "";
        }
        return " Cargaste " + String.format(SPANISH, "%.1f", kwh.setScale(1, RoundingMode.HALF_UP)) + " kWh.";
    }

    private static String payment(NotificationToDispatch request, ChargingFacts charging) {
        String status = charging.paymentStatus() == null ? "" : charging.paymentStatus();
        return switch (status) {
            case "CHARGED" ->
                request.hasDeposit()
                        ? " Descontamos la seña y cobramos el resto a tu tarjeta."
                        : " La cobramos a tu tarjeta.";
            case "NOT_REQUIRED" ->
                request.hasDeposit()
                        ? " La seña cubrió el total, así que no hay otro cobro."
                        : " No hubo nada que cobrar.";
            case "PENDING_SETTLEMENT" -> " El cobro se procesa en unos minutos.";
            default -> "";
        };
    }

    /** " (reintento 1 de 3)", o nada si el evento no trae los números. */
    private static String attemptOf(NotificationToDispatch request) {
        DebtFacts debt = request.debt();
        if (debt == null || debt.attempt() == null || debt.maxAttempts() == null) {
            return "";
        }
        return request.type() == NotificationType.DEBT_DEFAULTED
                ? " (" + debt.attempt() + " de " + debt.maxAttempts() + ")"
                : " (reintento " + debt.attempt() + " de " + debt.maxAttempts() + ")";
    }

    /**
     * "en 20 minutos", calculado de lo que viajó en el evento. El intervalo no está escrito acá: así
     * cambiarlo en Pagos no deja el aviso mintiendo.
     */
    private static String untilNextAttempt(DebtFacts debt) {
        if (debt.nextAttemptAt() == null || debt.occurredAt() == null) {
            return "más tarde";
        }
        long seconds = Duration.between(debt.occurredAt(), debt.nextAttemptAt()).toSeconds();
        if (seconds < SECONDS_PER_MINUTE) {
            return "en menos de un minuto";
        }
        long minutes = Math.round(seconds / (double) SECONDS_PER_MINUTE);
        return minutes == 1 ? "en 1 minuto" : "en " + minutes + " minutos";
    }

    /** Qué pasó con la seña al cancelar. Sin seña, lo de siempre: el horario quedó libre. */
    private String cancelledDeposit(NotificationToDispatch request) {
        if (!request.hasDeposit() || request.depositRefunded() == null) {
            return "El horario quedó libre.";
        }
        if (request.depositRefunded()) {
            return "Te reintegramos la seña.";
        }
        return "Como faltaban menos de " + noticeHours(request) + " para el inicio, la seña no se devuelve.";
    }

    /**
     * "Pasaron los 15 minutos de tolerancia", con los minutos que viajaron en el evento, para no
     * tenerlos escritos acá aparte de {@code ecopedia.booking.no-show-grace}. Un mensaje que no los
     * trae (anterior al 28/11, o guardado en el outbox) dice lo mismo sin el número.
     */
    private static String graceElapsed(NotificationToDispatch request) {
        Integer minutes = request.noShowGraceMinutes();
        if (minutes == null) return "Pasó el tiempo de tolerancia";
        return minutes == 1 ? "Pasó el minuto de tolerancia" : "Pasaron los " + minutes + " minutos de tolerancia";
    }

    /** "5 horas", calculado del plazo que viajó en el evento. */
    private static String noticeHours(NotificationToDispatch request) {
        if (request.depositRefundableUntil() == null) {
            return "el plazo de devolución";
        }
        long hours = Duration.between(request.depositRefundableUntil(), request.windowStart())
                .toHours();
        return hours == 1 ? "1 hora" : hours + " horas";
    }

    private String where(NotificationToDispatch request, StationInfo station, boolean withAddress) {
        if (station == null) {
            return "del conector " + request.connectorId();
        }
        String place = "en " + station.name();
        if (withAddress && station.address() != null && !station.address().isBlank()) {
            place += " (" + station.address() + ")";
        }
        if (station.connectorType() != null) {
            place += ", conector " + station.connectorType();
        }
        return place;
    }

    /** "miércoles 30/09 de 10:00 a 11:00", en la zona del conductor. */
    private String when(NotificationToDispatch request) {
        var start = request.windowStart().atZone(zone);
        var end = request.windowEnd().atZone(zone);
        return DAY.format(start) + " de " + TIME.format(start) + " a " + TIME.format(end);
    }
}
