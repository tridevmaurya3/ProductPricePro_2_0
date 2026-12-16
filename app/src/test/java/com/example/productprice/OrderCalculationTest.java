package com.example.productprice;

import com.example.productprice.model.CartItem;
import com.example.productprice.model.Product;
import com.example.productprice.model.SavedQuotationItem;
import com.example.productprice.util.BillingPrice;
import com.example.productprice.util.OrderCalculation;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

/** Monetary regressions use synthetic models, not customer orders or licensed catalog files. */
public class OrderCalculationTest {
  static Product item(String metadata, double vp, int[] prices) {
    Product p=new Product();
    p.setName("Test item"); p.setVp(vp);
    p.setFullPrice(prices[0]); p.setPrice15(prices[1]); p.setPrice25(prices[2]);
    p.setPrice35(prices[3]); p.setPrice42(prices[4]); p.setPrice50(prices[5]);
    p.setBillingData(metadata);
    return p;
  }
  static void check(boolean ok,String reason) { if(!ok)throw new AssertionError(reason); }
  @Test public void checkoutAndSnapshot() {
    Product p=item("111500,106190,90877,97186,87645,78103,71424,63789",9.6,
      new int[]{1115,972,876,781,714,638});
    CartItem i=new CartItem(p,2,"Price@50");
    OrderCalculation order=OrderCalculation.calculate(Collections.singletonList(i),false,100,5);
    check(order.retail==212380&&order.discount==90878,"Discount uses unit earn base");
    check(order.productGst==6075&&order.deliveryGst==500,"Tax rounding");
    check(order.total==138077,"Checkout total");
    check(OrderCalculation.calculate(Collections.singletonList(i),true,100,5).total==127577,"Pickup");
    check(OrderCalculation.calculate(Collections.singletonList(i),false,100).total==138077,"Uniform auto delivery estimate");
    SavedQuotationItem saved=SavedQuotationItem.fromCartItem(0,i,0);
    check(saved.toCartItem().getLinePaise()==127577,"Saved quotation reopens exact price");
    i.setQuantity(11);
    check(OrderCalculation.calculate(Collections.singletonList(i),false,100,5).delivery==0,"Free above 100 VP");
    Product legacy=item("",1,new int[]{100,90,80,70,60,50});
    CartItem old=new CartItem(legacy,2,"Price@50");
    check(OrderCalculation.calculate(Collections.singletonList(old),false,100).total==20000,"Legacy inclusive delivery");
    i.setQuantity(2);
    OrderCalculation mixed=OrderCalculation.calculate(Arrays.asList(i,old),false,100);
    check(mixed.uncertain&&mixed.delivery==10000,"Unknown mixed rate flagged");
    check(OrderCalculation.calculate(Arrays.asList(i,old),false,100,18).delivery==11800,"Explicit delivery tax");
    p.setPrice50(999);
    check(BillingPrice.rate(p,"Price@50")==-1,"Manual change invalidates old tax basis");
  }
  public static void main(String[] args){new OrderCalculationTest().checkoutAndSnapshot();System.out.println("Order calculation regression passed");}
}
