package com.example.productprice.util;

import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.regex.*;

/** Canonical company dates, independent of locale, separators and abbreviated month names. */
public final class CatalogDates {
  private CatalogDates() {}

  private static final Pattern LABEL = Pattern.compile(
      "(?i)\\beffective\\s*date\\s*[:\\-–]?\\s*");
  private static final Pattern DAY_FIRST = Pattern.compile(
      "(?i)^(\\d{1,2})(?:st|nd|rd|th)?[\\s./–-]+([a-z]{3,9}|\\d{1,2})[\\s./–-]+(\\d{4}|\\d{2})(?![0-9])");
  private static final Pattern ISO = Pattern.compile(
      "^(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})(?![0-9])");

  public static String fromText(String text) {
    Matcher label = LABEL.matcher(text == null ? "" : text);
    String found = "";
    while (label.find()) {
      String date = normalize(text.substring(label.end()));
      if (date.isEmpty()) continue;
      if (!found.isEmpty() && !found.equals(date)) return "";
      found = date;
    }
    return found;
  }

  public static String normalize(String text) {
    String value = text == null ? "" : text.trim();
    Matcher iso = ISO.matcher(value);
    if (iso.find()) return canonical(iso.group(3), iso.group(2), iso.group(1));
    Matcher m = DAY_FIRST.matcher(value);
    return m.find() ? canonical(m.group(1), m.group(2), m.group(3)) : "";
  }

  private static String canonical(String day, String month, String year) {
    if (year.length() == 2) year = "20" + year;
    String format = month.matches("\\d+") ? "d M yyyy" : "d MMM yyyy";
    SimpleDateFormat parser = new SimpleDateFormat(format, Locale.ENGLISH);
    parser.setLenient(false);
    String input = day + " " + month + " " + year;
    ParsePosition pos = new ParsePosition(0);
    Date date = parser.parse(input, pos);
    if (date == null || pos.getIndex() != input.length()) return "";
    return new SimpleDateFormat("d MMMM yyyy", Locale.ENGLISH).format(date);
  }

  public static boolean isOlder(String next, String current) {
    String a = normalize(next), b = normalize(current);
    if (a.isEmpty() || b.isEmpty()) return false;
    SimpleDateFormat f = new SimpleDateFormat("d MMMM yyyy", Locale.ENGLISH);
    try { return f.parse(a).before(f.parse(b)); }
    catch (Exception ignored) { return false; }
  }
}
