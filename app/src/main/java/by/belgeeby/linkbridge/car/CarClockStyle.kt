package by.belgeeby.linkbridge.car

/** Stable IDs: never reorder or reuse persisted IDs. */
internal enum class CarClockStyle(val id: String, val title: String, val isAnalog: Boolean = false) {
    CLASSIC("classic", "Классика"),
    MINIMAL("minimal", "Минимализм"),
    NEON("neon", "Неон"),
    FLIP("flip", "Перекидные"),
    LED("led", "LED-дисплей"),
    SPORT("sport", "Спортивные"),
    ANALOG_CLASSIC("analog_classic", "Классический", true),
    ANALOG_GT("analog_gt", "Спортивный GT", true),
    ANALOG_NEON("analog_neon", "Неоновый", true),
    ANALOG_MINIMAL("analog_minimal", "Минималистичный", true),
    ANALOG_LUXURY("analog_luxury", "Luxury", true),
    ANALOG_CAR("analog_car", "Автомобильный", true);

    companion object {
        fun fromId(id: String?): CarClockStyle = values().firstOrNull { it.id == id } ?: CLASSIC
    }
}
