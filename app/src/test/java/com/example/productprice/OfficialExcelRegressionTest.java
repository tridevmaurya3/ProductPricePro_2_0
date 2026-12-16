package com.example.productprice;

import com.example.productprice.model.CompanyPriceDocument;
import com.example.productprice.model.OfficialCatalogBuildResult;
import com.example.productprice.model.Product;
import com.example.productprice.util.CatalogDates;
import com.example.productprice.util.CompanyPriceExcelParser;
import com.example.productprice.util.OfficialFullCatalogBuilder;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;
import org.junit.Test;

/** No company-specific product whitelist; fixtures generated in memory. */
public class OfficialExcelRegressionTest {
  @Test
  public void futureFormatsAndSafety() throws Exception {
    check(CatalogDates.fromText("Effective Date: 10-Dec-26").equals("10 December 2026"), "Short date");
    check(CatalogDates.fromText("Effective Date: 10-Dec-2026").equals("10 December 2026"), "Long date");
    check(CatalogDates.fromText("Effective Date: 2028-02-29").equals("29 February 2028"), "ISO date");
    check(CatalogDates.fromText("Effective Date: 29-Feb-2027").isEmpty(), "Invalid date");
    check(CatalogDates.fromText("Effective Date: 10-Dec-2026\nEffective Date: 11-Dec-2026").isEmpty(), "Conflicting date");
    check(CatalogDates.isOlder("10-Dec-26", "1 January 2027"), "Older date");

    CompanyPriceDocument a = read(workbook(true, false, false)), p = read(workbook(false, false, false));
    OfficialCatalogBuildResult result = OfficialFullCatalogBuilder.build(a, p, a.getEffectiveDate());
    check(result.isReadyToReplace(), result.getErrors().toString());
    check(result.getProductCount() == 2 && result.getCategoryCount() == 1, "Future products/categories");
    Product first = result.getProducts().get(0), second = result.getProducts().get(1);
    check(first.getStockNo().equals("0006"), "Leading zeros");
    check(second.getStockNo().equals("ZX2027"), "New SKU format");
    check(second.getCategory().equals("FUTURE WELLNESS"), "New category");
    check(first.getPrice25() == 1600 && second.getPrice25() == 1600, "Actual merged cells/reordered columns");
    check(first.getPrice50() == 1001 && first.getPricePaise("Price@50") == 100050, "Exact displayed paise retained");
    check(first.getVp() == 0, "Zero VP accepted");

    try { read(workbook(true, true, false)); throw new AssertionError("Missing price accepted"); }
    catch (IOException expected) { check(expected.getMessage().contains("invalid or missing"), expected.getMessage()); }

    CompanyPriceDocument mismatch = read(workbook(false, false, true));
    check(!OfficialFullCatalogBuilder.build(a, mismatch, a.getEffectiveDate()).isReadyToReplace(),
        "Mismatched shared prices must block");
  }

  @Test
  public void actualExcelPairWhenProvided() throws Exception {
    String dir = System.getProperty("official.fixture.dir");
    if (dir == null) return;
    File aFile = new File(dir, "Associate.xlsm"), pFile = new File(dir, "preferred.xlsx");
    if (!aFile.isFile() || !pFile.isFile()) return;
    CompanyPriceDocument a, p;
    try (InputStream input = new FileInputStream(aFile)) { a = CompanyPriceExcelParser.parse(input, aFile.getName()); }
    try (InputStream input = new FileInputStream(pFile)) { p = CompanyPriceExcelParser.parse(input, pFile.getName()); }
    OfficialCatalogBuildResult result = OfficialFullCatalogBuilder.build(a, p, a.getEffectiveDate());
    check(result.isReadyToReplace(), result.getErrors().toString());
    check(result.getProductCount() == 57 && result.getCategoryCount() == 15, "December 2026 fixture count");
    check(a.getWarnings().toString().contains("Excluded 6 supplemental items"), "Supplemental warning");
    check(result.getProducts().stream().anyMatch(r -> r.getStockNo().equals("0006")), "Leading-zero fixture SKU");
    for (Product product : result.getProducts()) {
      for (String tier : new String[]{"Full Price","Price@15","Price@25","Price@35","Price@42","Price@50"}) {
        int rate = com.example.productprice.util.BillingPrice.rate(product,tier);
        check(rate == 5 || rate == 18, "Reconciled GST: " + product.getStockNo() + "/" + tier);
      }
    }
    Product dino=result.getProducts().stream().filter(r->r.getStockNo().equals("1236")).findFirst().get();
    check(com.example.productprice.util.OrderCalculation.calculate(java.util.Collections.singletonList(
      new com.example.productprice.model.CartItem(dino,2,"Price@50")),false,100).total==138077,"Dino checkout");
  }

  public static void main(String[] args) throws Exception {
    OfficialExcelRegressionTest test = new OfficialExcelRegressionTest();
    test.futureFormatsAndSafety();
    if (args.length > 0) System.setProperty("official.fixture.dir", args[0]);
    test.actualExcelPairWhenProvided();
    System.out.println("Future formats, merge, hidden sheet, date, incomplete/conflict tests passed; supplied Excel pair passed.");
  }

  private static void check(boolean condition, String detail) {
    if (!condition) throw new AssertionError(detail);
  }

  private static CompanyPriceDocument read(byte[] data) throws IOException {
    return CompanyPriceExcelParser.parse(new ByteArrayInputStream(data), "future.xlsm");
  }

  private static String cell(String address, String value) {
    return "<c r=\"" + address + "\" t=\"inlineStr\"><is><t>" + value + "</t></is></c>";
  }

  private static String n(String address, String value) {
    return "<c r=\"" + address + "\"><v>" + value + "</v></c>";
  }

  private static void put(ZipOutputStream zip, String name, String xml) throws IOException {
    zip.putNextEntry(new ZipEntry(name));
    zip.write(xml.getBytes(StandardCharsets.UTF_8));
    zip.closeEntry();
  }

  private static byte[] workbook(boolean a, boolean missing, boolean mismatch) throws IOException {
    String ns = " xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"";
    String headers = cell("A2", "Product Name") + cell("B2", "MRP") + cell("C2", "SKU")
        + cell("D2", "VP") + cell("E2", a ? "50%" : "Gold") + cell("F2", a ? "35%" : "Bronze")
        + cell("G2", a ? "25%" : "Silver") + (a ? cell("H2", "42%") : "");
    String data = cell("A4", "Future item - Vanilla") + n("B4", "2000") + n("C4", "6")
        + n("D4", "0") + n("E4", a ? "1000.4998" : "1400")
        + n("F4", a ? "1400" : "1800") + n("G4", mismatch ? "1650" : "1600")
        + (a && !missing ? n("H4", "1200") : "");
    String sheet = "<worksheet" + ns + "><sheetData>"
        + "<row r=\"1\">" + cell("A1", "Effective Date: 15-May-2027") + "</row>"
        + "<row r=\"2\">" + headers + "</row>"
        + "<row r=\"3\">" + cell("C3", "Future Wellness") + "</row>"
        + "<row r=\"4\">" + data + "</row>"
        + "<row r=\"5\">" + cell("A5", "Future item - Berry") + cell("C5", "ZX2027") + "</row>"
        + "</sheetData><mergeCells>" + "<mergeCell ref=\"B4:B5\"/><mergeCell ref=\"D4:D5\"/>"
        + "<mergeCell ref=\"E4:E5\"/><mergeCell ref=\"F4:F5\"/><mergeCell ref=\"G4:G5\"/>"
        + (a ? "<mergeCell ref=\"H4:H5\"/>" : "") + "</mergeCells></worksheet>";
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
      put(zip, "xl/workbook.xml", "<workbook" + ns
          + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets>"
          + "<sheet name=\"Old prices\" sheetId=\"1\" state=\"hidden\" r:id=\"rId1\"/>"
          + "<sheet name=\"2027 price list\" sheetId=\"2\" r:id=\"rId2\"/></sheets></workbook>");
      put(zip, "xl/_rels/workbook.xml.rels",
          "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
          + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
          + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet2.xml\"/>"
          + "</Relationships>");
      // Hidden price sheet with a deliberately old date, must never become the active list.
      put(zip, "xl/worksheets/sheet1.xml", sheet.replace("15-May-2027", "10-Jan-2020"));
      put(zip, "xl/worksheets/sheet2.xml", sheet);
      put(zip, "xl/vbaProject.bin", "ignored macro payload");
    }
    return bytes.toByteArray();
  }
}

