package com.bw.ardenner.template.model;

import java.time.LocalDate;

/**
 * Two dates, the value of a field of the format {@link FieldDef.Format#PERIOD}.
 *
 * @param start Null if only the end is known.
 * @param end   Null if only the start is known.
 */
public record DatePeriod(LocalDate start, LocalDate end) {
}
