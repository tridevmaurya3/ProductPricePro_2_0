package com.example.productprice.util;

import android.content.Context;
import android.net.Uri;
import com.example.productprice.model.CompanyPriceDocument;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import java.io.InputStream;

/** Opens the original company PDFs; the layout reader handles merged cells and new headings. */
public final class CompanyPricePdfParser {
  private CompanyPricePdfParser() {}

  public static CompanyPriceDocument parse(Context context, Uri uri, String name) throws Exception {
    if (context == null || uri == null) throw new IllegalArgumentException("Select a PDF");
    try (InputStream input = context.getContentResolver().openInputStream(uri)) {
      if (input == null) throw new IllegalArgumentException("Cannot open PDF");
      return parse(context, input, name);
    }
  }

  static CompanyPriceDocument parse(Context context, InputStream input, String name) throws Exception {
    PDFBoxResourceLoader.init(context.getApplicationContext());
    CompanyPriceDocument result = new CompanyPriceDocument();
    result.setSourceName(name);
    try (PDDocument pdf = PDDocument.load(input)) {
      LayoutCatalogParser.read(pdf, result);
    }
    return result;
  }

  static String readEffectiveDate(String text) {
    return CatalogDates.fromText(text);
  }
}
