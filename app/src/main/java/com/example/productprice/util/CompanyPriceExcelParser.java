package com.example.productprice.util;

import com.example.productprice.model.CompanyPriceDocument;
import com.example.productprice.model.CompanyPriceRow;
import java.io.*;
import java.net.URI;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;
import javax.xml.parsers.*;
import org.w3c.dom.*;
import org.xml.sax.InputSource;

/**
 * Read-only OOXML price list reader (XLSX/XLSM). No formula evaluation, macro execution,
 * external links, network, or workbook modification. Only visible, recognized price sheets.
 */
public final class CompanyPriceExcelParser {
  private CompanyPriceExcelParser() {}
  private static final int MAX_PART = 12 * 1024 * 1024;
  private static final int MAX_TOTAL = 48 * 1024 * 1024;
  private static final int MAX_ROWS = 20000;
  private static final Pattern ADDRESS = Pattern.compile("([A-Z]{1,3})([1-9][0-9]{0,5})");
  private static final String REL_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";

  public static CompanyPriceDocument parse(InputStream source, String filename) throws IOException {
    try {
      Map<String, byte[]> parts = readParts(source);
      Document book = xml(required(parts, "xl/workbook.xml"));
      Document rels = xml(required(parts, "xl/_rels/workbook.xml.rels"));
      Map<String, String> targets = new HashMap<>();
      for (Element rel : elements(rels, "Relationship")) {
        if (!rel.getAttribute("Type").endsWith("/worksheet")
            || "External".equalsIgnoreCase(rel.getAttribute("TargetMode"))) continue;
        URI path = URI.create("xl/").resolve(rel.getAttribute("Target")).normalize();
        String key = path.getPath();
        if (key != null && key.startsWith("/")) key = key.substring(1);
        if (path.isAbsolute() || key == null || !key.startsWith("xl/")) continue;
        targets.put(rel.getAttribute("Id"), key);
      }
      List<String> shared = new ArrayList<>();
      if (parts.containsKey("xl/sharedStrings.xml")) {
        for (Element si : elements(xml(parts.get("xl/sharedStrings.xml")), "si"))
          shared.add(richText(si));
      }
      CompanyPriceDocument result = null;
      for (Element sheet : elements(book, "sheet")) {
        String state = sheet.getAttribute("state");
        if (!state.isEmpty() && !"visible".equalsIgnoreCase(state)) continue;
        String id = sheet.getAttributeNS(REL_NS, "id");
        if (id.isEmpty()) id = sheet.getAttribute("r:id");
        String target = targets.get(id);
        if (target == null) continue;
        Table table = new Table(xml(required(parts, target)), shared);
        CompanyPriceDocument candidate = readTable(table, filename, sheet.getAttribute("name"));
        if (candidate == null) continue;
        if (result != null)
          throw new IOException("More than one visible official price sheet; select a workbook with one current price list.");
        result = candidate;
      }
      if (result == null) throw new IOException("No visible sheet with Stock No., Product Name, VP, MRP and recognized price tiers.");
      return result;
    } catch (IOException e) { throw e; }
    catch (Exception e) { throw new IOException("Cannot read Excel price list: " + e.getMessage(), e); }
  }

  private static Map<String, byte[]> readParts(InputStream source) throws IOException {
    Map<String, byte[]> result = new HashMap<>();
    int total = 0, entries = 0;
    try (ZipInputStream zip = new ZipInputStream(source)) {
      ZipEntry entry;
      byte[] buffer = new byte[8192];
      while ((entry = zip.getNextEntry()) != null) {
        if (++entries > 2000) throw new IOException("Excel file has too many entries.");
        String name = entry.getName();
        // VBA, external link parts, images, etc. are never interpreted.
        boolean keep = name.equals("xl/workbook.xml") || name.equals("xl/_rels/workbook.xml.rels")
            || name.equals("xl/sharedStrings.xml")
            || (name.startsWith("xl/worksheets/") && name.endsWith(".xml") && !name.contains("/_rels/"));
        ByteArrayOutputStream data = keep ? new ByteArrayOutputStream() : null;
        int n, part = 0;
        while ((n = zip.read(buffer)) != -1) {
          total += n; part += n;
          if (total > MAX_TOTAL || part > MAX_PART) throw new IOException("Excel file exceeds safe import size.");
          if (keep) data.write(buffer, 0, n);
        }
        if (keep && result.put(name, data.toByteArray()) != null)
          throw new IOException("Duplicate Excel part: " + name);
        zip.closeEntry();
      }
    }
    return result;
  }

  private static byte[] required(Map<String, byte[]> parts, String name) throws IOException {
    byte[] data = parts.get(name);
    if (data == null) throw new IOException("Missing Excel workbook part: " + name);
    return data;
  }

  private static Document xml(byte[] data) throws Exception {
    // OOXML uses UTF-8/UTF-16 XML. Reject DTDs even on Android factories that do not
    // implement every optional JAXP feature; resolver also refuses external entities.
    String scan = new String(data, StandardCharsets.UTF_8).replace("\u0000", "");
    if (scan.toUpperCase(Locale.ROOT).contains("<!DOCTYPE") || scan.contains("<!ENTITY"))
      throw new IOException("Unsafe XML declaration in Excel file.");
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setNamespaceAware(true);
    factory.setExpandEntityReferences(false);
    try { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); }
    catch (ParserConfigurationException ignored) {}
    DocumentBuilder parser = factory.newDocumentBuilder();
    parser.setEntityResolver((publicId, systemId) -> { throw new org.xml.sax.SAXException("External XML entities are not allowed"); });
    return parser.parse(new InputSource(new ByteArrayInputStream(data)));
  }

  private static List<Element> elements(Node node, String local) {
    NodeList list = node instanceof Document
        ? ((Document) node).getElementsByTagNameNS("*", local)
        : ((Element) node).getElementsByTagNameNS("*", local);
    List<Element> out = new ArrayList<>();
    for (int i = 0; i < list.getLength(); i++) out.add((Element) list.item(i));
    return out;
  }
  private static String firstText(Element element, String tag) {
    List<Element> nodes = elements(element, tag);
    return nodes.isEmpty() ? "" : nodes.get(0).getTextContent();
  }
  private static String richText(Element element) {
    StringBuilder out = new StringBuilder();
    for (Element t : elements(element, "t")) {
      Node parent = t.getParentNode();
      if (parent instanceof Element && "rPh".equals(parent.getLocalName())) continue;
      out.append(t.getTextContent());
    }
    return out.toString();
  }

  private static final class Cell {
    final String value;
    Cell(String value) { this.value = value; }
  }
  private static final class Area {
    final int r1, c1, r2, c2;
    Area(int[] a, int[] b) { r1 = a[0]; c1 = a[1]; r2 = b[0]; c2 = b[1]; }
    boolean contains(int r, int c) { return r >= r1 && r <= r2 && c >= c1 && c <= c2; }
  }
  private static int[] address(String ref) throws IOException {
    Matcher m = ADDRESS.matcher(ref);
    if (!m.matches()) throw new IOException("Invalid Excel cell address: " + ref);
    int col = 0;
    for (char ch : m.group(1).toCharArray()) col = col * 26 + ch - 'A' + 1;
    int row = Integer.parseInt(m.group(2));
    if (row > MAX_ROWS || col > 16384) throw new IOException("Excel price sheet is too large.");
    return new int[] {row, col};
  }

  private static final class Table {
    final TreeMap<Integer, TreeMap<Integer, Cell>> rows = new TreeMap<>();
    final List<Area> merges = new ArrayList<>();
    Table(Document sheet, List<String> shared) throws IOException {
      for (Element c : elements(sheet, "c")) {
        int[] a = address(c.getAttribute("r"));
        String type = c.getAttribute("t"), value = firstText(c, "v");
        if ("s".equals(type)) {
          try { value = shared.get(Integer.parseInt(value)); }
          catch (RuntimeException e) { throw new IOException("Invalid shared string at " + c.getAttribute("r")); }
        } else if ("inlineStr".equals(type)) value = richText(c);
        else if ("e".equals(type)) value = "#ERROR:" + value;
        if (!elements(c, "f").isEmpty() && value.isEmpty()) value = "#ERROR:formula has no saved value";
        if (!value.isEmpty())
          rows.computeIfAbsent(a[0], k -> new TreeMap<>()).put(a[1], new Cell(value.trim()));
      }
      for (Element merge : elements(sheet, "mergeCell")) {
        String[] range = merge.getAttribute("ref").split(":");
        if (range.length != 2) throw new IOException("Invalid merged Excel cell range.");
        Area area = new Area(address(range[0]), address(range[1]));
        if (area.r2 < area.r1 || area.c2 < area.c1) throw new IOException("Invalid merged Excel cell range.");
        merges.add(area);
      }
      if (merges.size() > 10000) throw new IOException("Too many merged cells.");
    }
    Cell direct(int r, int c) { Map<Integer, Cell> row = rows.get(r); return row == null ? null : row.get(c); }
    Cell cell(int r, int c) {
      Cell cell = direct(r, c);
      if (cell != null) return cell;
      // No blanket forward-fill: only actual Excel merge ranges can supply a shared price.
      for (Area a : merges) if (a.contains(r, c)) return direct(a.r1, a.c1);
      return null;
    }
    String value(int r, int c) { Cell cell = cell(r, c); return cell == null ? "" : cell.value; }
    String directValue(int r, int c) { Cell cell = direct(r, c); return cell == null ? "" : cell.value; }
  }

  private static final class Header {
    final int row;
    int stock, name, vp, mrp, retail, earn, p15, p25, p35, p42, p50;
    Header(int row) { this.row = row; }
    boolean identity() { return stock > 0 && name > 0; }
    boolean core() { return identity() && vp > 0 && mrp > 0; }
    boolean associate() { return core() && p15 == 0 && p25 > 0 && p35 > 0 && p42 > 0 && p50 > 0; }
    boolean preferred() { return core() && p15 > 0 && p25 > 0 && p35 > 0 && p42 == 0 && p50 == 0; }
  }
  private static Header header(int row, Map<Integer, Cell> cells) {
    Header h = new Header(row);
    for (Map.Entry<Integer, Cell> entry : cells.entrySet()) {
      int col = entry.getKey();
      String raw = entry.getValue().value.toLowerCase(Locale.ROOT).trim();
      String v = raw.replaceAll("[^a-z0-9%]", "");
      if (v.matches("stock(no|number|code)?|sku|item(no|number|code)|productcode")) h.stock = col;
      else if (v.matches("productname|itemname|description|productdescription|name")) h.name = col;
      else if (v.matches("vp|volumepoints?|volpoints?")) h.vp = col;
      else if (v.matches("mrp(incl(?:usiveof)?gst)?|maximumretailprice|fullprice")) h.mrp = col;
      else if (v.matches("retailprice|rp")) h.retail = col;
      else if (v.matches("earnbase|earningbase|eb")) h.earn = col;
      else if (v.startsWith("bronze") || tier(raw, v, 15)) h.p15 = col;
      else if (v.startsWith("silver") || tier(raw, v, 25)) h.p25 = col;
      else if (v.startsWith("gold") || tier(raw, v, 35)) h.p35 = col;
      else if (tier(raw, v, 42)) h.p42 = col;
      else if (tier(raw, v, 50)) h.p50 = col;
    }
    return h;
  }

  private static boolean tier(String raw, String normalized, int percent) {
    if (normalized.equals(String.valueOf(percent)) || normalized.endsWith(percent + "%")) return true;
    try { return Math.abs(Double.parseDouble(raw) - percent / 100d) < .000001; }
    catch (NumberFormatException ignored) { return false; }
  }

  private static CompanyPriceDocument readTable(Table table, String filename, String sheet) throws IOException {
    Header active = null;
    for (Map.Entry<Integer, TreeMap<Integer, Cell>> row : table.rows.entrySet()) {
      Header h = header(row.getKey(), row.getValue());
      if (h.associate() || h.preferred()) { active = h; break; }
    }
    if (active == null) return null;
    boolean associate = active.associate();
    StringBuilder title = new StringBuilder();
    for (Map<Integer, Cell> row : table.rows.headMap(active.row).values())
      for (Cell cell : row.values()) title.append(cell.value).append('\n');
    String date = CatalogDates.fromText(title.toString());
    if (date.isEmpty()) throw new IOException(sheet + ": missing, invalid or conflicting Effective Date.");
    CompanyPriceDocument output = new CompanyPriceDocument();
    output.setSourceName(filename);
    output.setEffectiveDate(date);
    output.setDocumentType(associate ? CompanyPriceDocument.DocumentType.ASSOCIATE
        : CompanyPriceDocument.DocumentType.PREFERRED_CUSTOMER);
    output.setRawText(title.toString());
    String category = "";
    boolean supplemental = false;
    int skipped = 0;
    for (Map.Entry<Integer, TreeMap<Integer, Cell>> row : table.rows.tailMap(active.row, false).entrySet()) {
      int r = row.getKey();
      Header h = header(r, row.getValue());
      if (h.identity()) {
        if (h.associate() || h.preferred()) {
          if (h.associate() != associate) throw new IOException(sheet + ": conflicting price-list types.");
          active = h; supplemental = false;
        } else {
          // A damaged core header must not be silently treated as a supplemental list.
          if (h.mrp > 0 || h.p15 > 0 || h.p25 > 0 || h.p35 > 0 || h.p42 > 0 || h.p50 > 0
              || h.retail == 0)
            throw new IOException(sheet + " row " + r + ": unsupported or incomplete price table header.");
          supplemental = true;
        }
        continue;
      }
      String stock = table.directValue(r, active.stock);
      String name = table.directValue(r, active.name);
      if (stock.toUpperCase(Locale.ROOT).startsWith("NOTES")) break;
      if (stock.isEmpty() && name.isEmpty()) continue;
      if (supplemental) {
        if (isStock(stock) && !name.isEmpty()) skipped++;
        continue;
      }
      if (isSupplemental(stock) && name.isEmpty()) { supplemental = true; continue; }
      if (isStock(stock)) {
        if (name.isEmpty()) throw new IOException(sheet + " row " + r + ": Stock " + stock + " has no product name.");
        if (category.isEmpty()) throw new IOException(sheet + " row " + r + ": category missing for " + stock);
        stock = normalizeStock(stock);
        CompanyPriceRow item = new CompanyPriceRow();
        item.setStockNo(stock);
        item.setProductName(name);
        item.setCategory(category);
        item.setRawLine(sheet + " row " + r);
        item.setVolumePoint(number(table, r, active.vp, "VP", true));
        item.setMrp(price(table, r, active.mrp, "MRP"));
        item.setPrice25(price(table, r, active.p25, "25% / Silver"));
        item.setPrice35(price(table, r, active.p35, "35% / Gold"));
        if (associate) {
          if (active.retail > 0) item.setRetailPrice(price(table, r, active.retail, "Retail Price"));
          if (active.earn > 0) item.setEarnBase(price(table, r, active.earn, "Earn Base"));
          item.setPrice42(price(table, r, active.p42, "42%"));
          item.setPrice50(price(table, r, active.p50, "50%"));
        } else item.setPrice15(price(table, r, active.p15, "15% / Bronze"));
        for (CompanyPriceRow existing : output.getRows())
          if (existing.getStockNo().equals(stock))
            throw new IOException(sheet + " row " + r + ": duplicate Stock No. " + stock);
        output.recordIdentity(stock);
        output.addRow(item);
      } else if (!stock.isEmpty() && name.isEmpty() && !stock.startsWith("#ERROR:")) {
        category = stock.trim().toUpperCase(Locale.ROOT);
      } else {
        throw new IOException(sheet + " row " + r + ": unrecognized product identity; import stopped.");
      }
    }
    if (output.getRows().isEmpty()) throw new IOException(sheet + ": no valid products.");
    if (skipped > 0) output.addWarning("Excluded " + skipped + " supplemental items outside the nutrition price table (no matching discount columns).");
    return output;
  }

  static boolean isSupplemental(String value) {
    String heading = value.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
    return heading.equals("APPLICATIONS") || heading.equals("ART OF PROMOTION") || heading.equals("LITERATURE");
  }

  static boolean isStock(String value) {
    return value != null && value.matches("(?i)(?=.*\\d)[A-Z0-9]{1,12}");
  }

  static String normalizeStock(String value) {
    String sku = value.trim().toUpperCase(Locale.ROOT);
    if (sku.matches("\\d{1,3}")) sku = ("0000" + sku).substring(sku.length());
    return sku;
  }

  private static double number(Table table, int row, int col, String label, boolean zeroAllowed) throws IOException {
    String value = table.value(row, col).replace(",", "").replace("₹", "").trim();
    try {
      if (!value.matches("[0-9]+(?:\\.[0-9]+)?")) throw new NumberFormatException();
      double n = Double.parseDouble(value);
      if (Double.isNaN(n) || Double.isInfinite(n) || n < 0 || (!zeroAllowed && n == 0) || n > Integer.MAX_VALUE - 1)
        throw new NumberFormatException();
      return n;
    } catch (NumberFormatException e) {
      throw new IOException("Excel row " + row + ": invalid or missing " + label + " (" + value + ").");
    }
  }

  private static int price(Table table, int row, int col, String label) throws IOException {
    // Official PDFs show two decimal places. Round the saved Excel number to the
    // displayed rupee/paise amount first, then use the app's whole-rupee model.
    double value = number(table, row, col, label, false);
    return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP)
        .setScale(0, RoundingMode.HALF_UP).intValueExact();
  }
}
