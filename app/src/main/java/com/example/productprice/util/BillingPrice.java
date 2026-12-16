package com.example.productprice.util;

import com.example.productprice.model.CompanyPriceRow;
import com.example.productprice.model.Product;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Exact imported monetary data; all calculations operate on integer paise. */
public final class BillingPrice {
  private BillingPrice() {}
  public static String encode(CompanyPriceRow a, CompanyPriceRow p) {
    StringBuilder b = new StringBuilder();
    for (int i=0;i<8;i++) {
      if(i>0)b.append(',');
      b.append((i==3?p:a).getPaise(i));
    }
    return b.toString();
  }
  private static long[] data(Product p) {
    String[] fields=p.getBillingData().split(",");
    if(fields.length!=8) return null;
    long[] v=new long[8];
    try { for(int i=0;i<8;i++) v[i]=Long.parseLong(fields[i]); }
    catch(NumberFormatException e){return null;}
    return v;
  }
  public static int tier(String tier) {
    String normalized=Product.normalizeTier(tier);
    return normalized.startsWith("Price@")?Integer.parseInt(normalized.substring(6)):0;
  }
  private static int index(String tier) {
    switch(tier(tier)) {
      case 15:return 3; case 25:return 4; case 35:return 5; case 42:return 6; case 50:return 7; default:return 0;
    }
  }
  public static long price(Product p,String tier) {
    long[] v=data(p);
    int i=index(tier);
    long old=p.getPriceForTier(tier);
    return v!=null && v[i]>=0 && (v[i]+50)/100==old?v[i]:old*100;
  }
  public static long percent(long paise,int rate) {
    return BigDecimal.valueOf(paise).multiply(BigDecimal.valueOf(rate))
      .divide(BigDecimal.valueOf(100),0,RoundingMode.HALF_UP).longValueExact();
  }
  /** A rate is accepted only if the source independently reconciles MRP and the selected tier. */
  public static int rate(Product p,String tier) {
    long[] v=data(p);
    if(v==null||v[1]<=0||v[2]<=0||v[2]>v[1]||price(p,tier)!=v[index(tier)])return -1;
    int d=tier(tier);
    long net=v[1]-percent(v[2],d);
    for(int r:new int[]{0,3,5,12,18,28,40}) {
      if(Math.abs(v[0]-v[1]-percent(v[1],r))<=2
          && Math.abs(v[index(tier)]-net-percent(net,r))<=2)return r;
    }
    return -1;
  }
  public static long net(Product p,String tier) {
    long[] v=data(p);
    return rate(p,tier)<0?price(p,tier):v[1]-percent(v[2],tier(tier));
  }
  public static long line(Product p,String tier,int qty) {
    long net=net(p,tier)*qty;
    int r=rate(p,tier);
    return r<0?net:net+percent(net,r);
  }
  public static String format(long paise) {return String.format(Locale.US,"%,.2f",paise/100.0);}
}
