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
    check(order.discountTier==50&&order.productGstRate==5&&order.deliveryGstRate==5,
        "Uniform checkout labels");
    check(order.deliveryBase()==10000&&!order.deliveryGstIncluded,"Delivery separated from GST");
    OrderCalculation auto=OrderCalculation.calculate(Collections.singletonList(i),false,100);
    check(auto.uncertain&&auto.deliveryGstRate==5&&auto.deliveryBase()==10000,
        "Auto delivery tax shown as estimate");
    OrderCalculation inclusive=OrderCalculation.calculate(Collections.singletonList(i),false,100,0);
    check(inclusive.deliveryGstIncluded&&inclusive.deliveryGst==0&&inclusive.deliveryBase()==10000,
        "Inclusive fee must not imply zero GST");
    Product other=item("118000,100000,80000,103840,94400,84960,78352,70800",4.5,
        new int[]{1180,1038,944,850,784,708});
    CartItem second=new CartItem(other,1,"Price@25");
    OrderCalculation verifiedMixed=OrderCalculation.calculate(Arrays.asList(i,second),false,100);
    check(verifiedMixed.fullBasis&&verifiedMixed.productGstRate==-1&&verifiedMixed.discountTier==-1,
        "Known mixed rates and tiers use mixed labels");
    check(verifiedMixed.deliveryGstIncluded&&verifiedMixed.uncertain,
        "Mixed tax makes automatic delivery fee inclusive");
    check(verifiedMixed.retail-verifiedMixed.discount+verifiedMixed.productGst==verifiedMixed.subtotal,
        "Mixed display rows reconcile product total");
    check(verifiedMixed.subtotal+verifiedMixed.deliveryBase()+verifiedMixed.deliveryGst==verifiedMixed.total,
        "Mixed display rows reconcile grand total");
    OrderCalculation empty=OrderCalculation.calculate(Collections.emptyList(),false,100);
    check(empty.total==0&&empty.productGstRate==-2&&empty.discountTier==-2,
        "Empty order has no rate labels");
    OrderCalculation pickupOrder=OrderCalculation.calculate(Collections.singletonList(i),true,100,5);
    check(pickupOrder.deliveryBase()==0&&pickupOrder.deliveryGst==0&&!pickupOrder.deliveryGstIncluded,
        "Pickup shows zero separate charges");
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
    check(!mixed.fullBasis&&mixed.deliveryGstIncluded,"Unverified retail discount and GST hidden");
    check(OrderCalculation.calculate(Arrays.asList(i,old),false,100,18).delivery==11800,"Explicit delivery tax");
    p.setPrice50(999);
    check(BillingPrice.rate(p,"Price@50")==-1,"Manual change invalidates old tax basis");
  }
  public static void main(String[] args){new OrderCalculationTest().checkoutAndSnapshot();System.out.println("Order calculation regression passed");}
}
