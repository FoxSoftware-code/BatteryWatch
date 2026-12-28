package pl.foxsoftware.batterywatch.data

import kotlin.math.abs
import kotlin.math.sign

/**
 * Jak telefon raportuje BATTERY_PROPERTY_CURRENT_NOW. Producenci robią to różnie: w µA (zgodnie z dokumentacją)
 * albo w mA, ze znakiem dodatnim przy ładowaniu albo przy rozładowaniu, a niektórzy zawsze jako wartość bezwzględną.
 * Konwencję poznajemy z odczytów i zapamiętujemy, bo z pojedynczej, małej wartości nie da się jej odgadnąć.
 *
 * [microAmps]: true, gdy urządzenie choć raz podało |wartość| ≥ [CurrentNormalizer.MICRO_AMP_THRESHOLD]
 * (w mA to byłoby ponad 20 A); false po [CurrentNormalizer.MILLI_AMP_READS] odczytach na baterii z włączonym ekranem,
 * z których każdy był mały (w µA oznaczałby pobór poniżej 20 mA przy świecącym ekranie, czego żaden telefon nie ma);
 * null = jeszcze nie wiadomo, a mały odczyt jest wtedy niejednoznaczny.
 * [milliAmpReads]: licznik takich odczytów do ustalenia [microAmps] = false.
 * [dischargeSign]: znak surowej wartości przy rozładowaniu (+1/-1), ustalany na baterii; null = nie wiadomo.
 * [signed]: przy podłączonej ładowarce widzieliśmy znak przeciwny do [dischargeSign], więc znak niesie kierunek
 * prądu. Bez tego (np. telefony podające zawsze wartość dodatnią) kierunek bierzemy ze statusu baterii.
 */
data class CurrentConvention(
    val microAmps: Boolean? = null,
    val milliAmpReads: Int = 0,
    val dischargeSign: Int? = null,
    val signed: Boolean = false,
)

/** Czysty Kotlin, bez Androida: testowany w CurrentNormalizerTest. */
object CurrentNormalizer {

    /** 20 000 mA to więcej, niż daje jakakolwiek ładowarka telefonu, więc taka wartość musi być w µA. */
    const val MICRO_AMP_THRESHOLD = 20_000

    /** Tyle małych odczytów z włączonym ekranem na baterii przesądza, że urządzenie podaje mA. */
    const val MILLI_AMP_READS = 5

    /** Przy włączonym ekranie pobór poniżej 50 mA jest niemożliwy, więc mniejsza wartość to szum, nie mA. */
    private const val MIN_SCREEN_ON_MA = 50

    /** Poniżej tego prądu (mA) znak bywa szumem, więc nie uczymy się z niego kierunku. */
    private const val MIN_SIGN_MA = 10

    /** Odczyty poza zakresem (np. Int.MIN_VALUE, gdy właściwość jest nieobsługiwana) pomijamy. */
    private const val MAX_RAW = 20_000_000

    private fun valid(raw: Int) = raw != Int.MIN_VALUE && abs(raw) <= MAX_RAW

    /**
     * Uzupełnia konwencję o to, czego uczy nowy odczyt. [onBattery]: ładowarka odłączona,
     * [screenOn]: ekran włączony (tylko wtedy mały odczyt świadczy o jednostce mA).
     */
    fun learn(c: CurrentConvention, raw: Int, onBattery: Boolean, screenOn: Boolean = false): CurrentConvention {
        if (!valid(raw) || raw == 0) return c
        var next = c
        if (next.microAmps != true && abs(raw) >= MICRO_AMP_THRESHOLD) {
            next = next.copy(microAmps = true, milliAmpReads = 0)
        } else if (next.microAmps == null && onBattery && screenOn && abs(raw) >= MIN_SCREEN_ON_MA) {
            val n = next.milliAmpReads + 1
            next = if (n >= MILLI_AMP_READS) next.copy(microAmps = false, milliAmpReads = 0) else next.copy(milliAmpReads = n)
        }
        val ma = toMa(raw, next)?.let(::abs) ?: return next
        if (ma < MIN_SIGN_MA) return next
        val s = raw.sign
        if (onBattery) {
            // Na baterii prąd może płynąć tylko z baterii. Zmiana znaku unieważnia wcześniejsze potwierdzenie.
            if (next.dischargeSign != s) next = next.copy(dischargeSign = s, signed = false)
        } else if (next.dischargeSign != null && s == -next.dischargeSign) {
            next = next.copy(signed = true)
        }
        return next
    }

    /**
     * Surowa wartość -> mA (ze znakiem surowej wartości). null = brak danych: odczyt nieobsługiwany albo mały odczyt,
     * zanim wiadomo, czy to µA, czy mA (8000 może znaczyć 8 mA albo 8 A).
     */
    fun toMa(raw: Int, c: CurrentConvention): Int? = when {
        !valid(raw) -> null
        raw == 0 -> 0
        c.microAmps == true || abs(raw) >= MICRO_AMP_THRESHOLD -> raw / 1000
        c.microAmps == false -> raw
        else -> null
    }

    /**
     * Prąd w mA, dodatni = pobór z baterii, ujemny = ładowanie baterii.
     * Gdy znak jest potwierdzony, przy ładowarce może wyjść dodatni (telefon bierze więcej, niż daje ładowarka).
     * [charging]: status CHARGING albo FULL; używany tylko, gdy konwencja znaku jest nieznana.
     * null = brak danych (zob. [toMa]).
     */
    fun dischargeMa(raw: Int, c: CurrentConvention, onBattery: Boolean, charging: Boolean): Int? {
        val ma = toMa(raw, c) ?: return null
        return when {
            onBattery -> abs(ma)
            c.signed && c.dischargeSign != null -> ma * c.dischargeSign
            charging -> -abs(ma)
            else -> abs(ma)
        }
    }
}
