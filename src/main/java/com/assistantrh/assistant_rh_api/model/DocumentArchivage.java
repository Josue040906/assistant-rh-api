package com.assistantrh.assistant_rh_api.model;

import java.time.OffsetDateTime;

/** Un document rangé aux archives : le moment, le compte et le nom de qui l'a rangé. */
public record DocumentArchivage(OffsetDateTime le, Integer par, String parNom) {
}
