package com.example.productprice.util;

import android.content.Context;
import android.net.Uri;
import com.example.productprice.model.CompanyPriceDocument;
import java.io.*;

/** One dispatcher, one normalized document model for PDF and Excel imports. */
public final class CompanyPriceFileParser {
  private CompanyPriceFileParser() {}

  public static CompanyPriceDocument parse(Context context, Uri uri, String name) throws Exception {
    if (context == null || uri == null) throw new IOException("Select an official price list.");
    try (InputStream source = context.getContentResolver().openInputStream(uri)) {
      if (source == null) throw new IOException("Cannot open " + name);
      BufferedInputStream input = new BufferedInputStream(source);
      input.mark(8);
      byte[] prefix = new byte[5];
      int n = 0, count;
      while (n < prefix.length && (count = input.read(prefix, n, prefix.length - n)) > 0) n += count;
      input.reset();
      if (n >= 4 && prefix[0] == 'P' && prefix[1] == 'K' && prefix[2] == 3 && prefix[3] == 4)
        return CompanyPriceExcelParser.parse(input, name);
      if (n == 5 && prefix[0] == '%' && prefix[1] == 'P' && prefix[2] == 'D'
          && prefix[3] == 'F' && prefix[4] == '-')
        return CompanyPricePdfParser.parse(context, input, name);
      throw new IOException("Unsupported file. Select an original PDF, XLSX or XLSM.");
    } catch (IOException e) {
      throw new IOException(name + ": " + e.getMessage(), e);
    }
  }
}
