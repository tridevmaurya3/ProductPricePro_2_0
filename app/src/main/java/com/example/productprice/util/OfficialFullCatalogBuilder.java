package com.example.productprice.util;

import com.example.productprice.model.CompanyPriceDocument;
import com.example.productprice.model.CompanyPriceRow;
import com.example.productprice.model.OfficialCatalogBuildResult;
import com.example.productprice.model.Product;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Reconciles complete official lists by Stock No., without using legacy database prices.
 * Associate supplies MRP/VP and 25/35/42/50; Preferred supplies Bronze (15).
 * Shared MRP/VP/Silver/Gold must match before a catalog can replace existing data.
 */
public final class OfficialFullCatalogBuilder {

  private OfficialFullCatalogBuilder() {}

  public static OfficialCatalogBuildResult build(
      CompanyPriceDocument associate, CompanyPriceDocument preferred, String effectiveDate) {
    OfficialCatalogBuildResult result = new OfficialCatalogBuildResult(effectiveDate);
    if (associate == null || preferred == null) {
      result.addError("Both official price lists are required.");
      return result;
    }
    if (associate.getDocumentType() != CompanyPriceDocument.DocumentType.ASSOCIATE
        || preferred.getDocumentType() != CompanyPriceDocument.DocumentType.PREFERRED_CUSTOMER
        || associate.getEffectiveDate().isEmpty()
        || preferred.getEffectiveDate().isEmpty()
        || !associate.getEffectiveDate().equalsIgnoreCase(preferred.getEffectiveDate())) {
      result.addError(
          "Select one Associate and one Preferred Customer price list with the same effective date.");
      return result;
    }
    result.setAssociateRows(associate.getDetectedIdentityCount());
    result.setPreferredRows(preferred.getDetectedIdentityCount());
    Map<String, CompanyPriceRow> a = new LinkedHashMap<>(), b = new LinkedHashMap<>();
    for (CompanyPriceRow r : associate.getRows()) {
      String stock = normalizeStock(r.getStockNo());
      if (stock.isEmpty() || a.put(stock, r) != null)
        result.addError("Associate: duplicate or missing Stock No. " + stock);
    }
    for (CompanyPriceRow r : preferred.getRows()) {
      String stock = normalizeStock(r.getStockNo());
      if (stock.isEmpty() || b.put(stock, r) != null)
        result.addError("Preferred: duplicate or missing Stock No. " + stock);
    }
    Set<String> stocks = new java.util.LinkedHashSet<>(a.keySet());
    stocks.addAll(b.keySet());
    Set<String> names = new java.util.HashSet<>();
    for (String stock : stocks) {
      CompanyPriceRow ar = a.get(stock), pr = b.get(stock);
      if (ar != null && pr != null) {
        if (!ar.hasAnyMappedPrice() && pr.hasAnyMappedPrice())
          fillGroup(ar, pr, associate.getPriceGroups(), true);
        if (!pr.hasAnyMappedPrice() && ar.hasAnyMappedPrice())
          fillGroup(pr, ar, preferred.getPriceGroups(), false);
      }
      CompanyPriceRow identity = ar != null ? ar : pr;
      String label = stock + " / " + identity.getProductName();
      if (ar == null
          || pr == null
          || ar.getMrp() <= 0
          || pr.getMrp() <= 0
          || pr.getPrice15() == null
          || ar.getPrice25() == null
          || ar.getPrice35() == null
          || ar.getPrice42() == null
          || ar.getPrice50() == null) {
        result.incrementSkippedIncompleteRows();
        result.addError(label + ": incomplete official price data; catalog has NOT been applied.");
        continue;
      }
      if (ar.getPaise(0) != pr.getPaise(0)
          || !sharedPrice(ar.getPaise(4), pr.getPaise(4))
          || !sharedPrice(ar.getPaise(5), pr.getPaise(5))
          || Math.abs(ar.getVolumePoint() - pr.getVolumePoint()) > .011) {
        result.addError(label + ": the two price lists disagree on MRP, VP or shared prices.");
        continue;
      }
      if (ar.getPaise(4) != pr.getPaise(4) || ar.getPaise(5) != pr.getPaise(5))
        result.addWarning(label + ": shared tier differs by one paise; Associate tier retained.");
      if (ar.getPrice25() <= 0 || ar.getPrice35() <= 0 || ar.getPrice42() <= 0
          || ar.getPrice50() <= 0 || pr.getPrice15() <= 0
          || ar.getPrice25() > ar.getMrp() || ar.getPrice35() > ar.getMrp()
          || ar.getPrice42() > ar.getMrp() || ar.getPrice50() > ar.getMrp()
          || pr.getPrice15() > ar.getMrp()) {
        result.addError(label + ": invalid discount price; import stopped.");
        continue;
      }
      String category =
          firstNonEmpty(pr.getCategory(), ar.getCategory()).replaceFirst("^VRITILIFE ", "");
      if (category.isEmpty()) {
        result.addError(label + ": category heading missing.");
        continue;
      }
      Product product = new Product();
      product.setStockNo(stock);
      product.setEffectiveDate(effectiveDate);
      product.setName(cleanProductName(identity.getProductName()));
      if (!names.add(normalizeName(product.getName())))
        product.setName(product.getName() + " [" + stock + "]");
      product.setCategory(category);
      product.setVp(ar.getVolumePoint());
      product.setFullPrice(ar.getMrp());
      product.setPrice15(pr.getPrice15());
      product.setPrice25(ar.getPrice25());
      product.setPrice35(ar.getPrice35());
      product.setPrice42(ar.getPrice42());
      product.setPrice50(ar.getPrice50());
      product.setBillingData(com.example.productprice.util.BillingPrice.encode(ar, pr));
      for (String tier : new String[] {"Full Price","Price@15","Price@25","Price@35","Price@42","Price@50"}) {
        if (BillingPrice.rate(product,tier)<0) {
          result.addWarning(label + ": tax basis could not be reconciled; published price retained, verify checkout.");
          break;
        }
      }
      product.setActive(true);
      result.addProduct(product);
    }
    for (String warning : associate.getWarnings()) {
      if (warning.contains("conflicting duplicate")) result.addError(warning);
      else if (warning.contains("supplemental items")) result.addWarning(warning);
    }
    for (String warning : preferred.getWarnings()) {
      if (warning.contains("conflicting duplicate")) result.addError(warning);
      else if (warning.contains("supplemental items")) result.addWarning(warning);
    }
    if (result.getErrors().isEmpty())
      result.addWarning(
          "Every detected Stock No. was reconciled across both price lists; shared price blocks were"
              + " completed using matching MRP, VP, Silver and Gold prices.");
    if (stocks.isEmpty()) result.addError("No product identities found.");
    return result;
  }

  private static void fillGroup(
      CompanyPriceRow target,
      CompanyPriceRow reference,
      List<CompanyPriceRow> groups,
      boolean associate) {
    CompanyPriceRow found = null;
    for (CompanyPriceRow group : groups) {
      if (group.getPaise(0) != reference.getPaise(0)
          || Math.abs(group.getVolumePoint() - reference.getVolumePoint()) > .011
          || !sharedPrice(group.getPaise(4), reference.getPaise(4))
          || !sharedPrice(group.getPaise(5), reference.getPaise(5))) continue;
      if (found != null
          && (found.getPaise(3) != group.getPaise(3)
              || found.getPaise(6) != group.getPaise(6)
              || found.getPaise(7) != group.getPaise(7))) return;
      found = group;
    }
    if (found == null) return;
    target.setPaise(0, found.getPaise(0));
    target.setVolumePoint(found.getVolumePoint());
    target.setPaise(4, found.getPaise(4));
    target.setPaise(5, found.getPaise(5));
    if (associate) {
      target.setPaise(1, found.getPaise(1));
      target.setPaise(2, found.getPaise(2));
      target.setPaise(6, found.getPaise(6));
      target.setPaise(7, found.getPaise(7));
    } else target.setPaise(3, found.getPaise(3));
  }

  private static String normalizeStock(String value) {
    return value == null ? "" : CompanyPriceExcelParser.normalizeStock(value);
  }

  private static String normalizeName(String value) {
    return value == null ? "" : value.trim().toLowerCase(Locale.US).replaceAll("\\s+", " ");
  }

  private static boolean sharedPrice(long a, long b) {
    return a >= 0 && b >= 0 && Math.abs(a - b) <= 1;
  }

  private static String firstNonEmpty(String a, String b) {
    return a != null && !a.trim().isEmpty() ? a.trim() : b == null ? "" : b.trim();
  }

  private static String cleanProductName(String value) {
    return value == null
        ? ""
        : value.replace("®", "").replace("™", "").replace("–", "-").replaceAll("\\s+", " ").trim();
  }
}


