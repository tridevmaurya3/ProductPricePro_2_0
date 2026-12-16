package com.example.productprice.util;

import com.example.productprice.model.CartItem;
import java.util.List;

/** Shared quotation arithmetic. Delivery tax is estimated only for verified uniform-rate carts. */
public final class OrderCalculation {
    public int quantity;
    public double vp;
    public long subtotal, delivery, total;
    public boolean uncertain;
    public long retail, discount, productGst, deliveryGst;
    public boolean fullBasis = true;
    /** Display metadata: -2 means empty, -1 means mixed or unverified. */
    public int discountTier = -2, productGstRate = -2, deliveryGstRate = -1;
    public boolean deliveryGstIncluded;
    public long deliveryBase() { return delivery - deliveryGst; }
    private OrderCalculation() {}
    public static OrderCalculation calculate(List<CartItem> items, boolean pickup, int charge) {
        return calculate(items,pickup,charge,-1);
    }
    public static OrderCalculation calculate(List<CartItem> items, boolean pickup, int charge, int deliveryRate) {
        OrderCalculation result = new OrderCalculation();
        int rate=-2;
        for(CartItem item:items) {
            result.quantity += item.getQuantity();
            result.vp += item.getTotalVp();
            result.subtotal += item.getLinePaise();
            int discountTier=BillingPrice.tier(item.getTier());
            if(result.discountTier==-2) result.discountTier=discountTier;
            else if(result.discountTier!=discountTier) result.discountTier=-1;
            int r=item.getRate();
            if(rate==-2)rate=r;
            else if(rate!=r)rate=-1;
            if(r<0) { result.uncertain=true; result.fullBasis=false; }
            else {
                long net=BillingPrice.net(item.getProduct(), item.getTier())*item.getQuantity();
                long retail=BillingPrice.net(item.getProduct(),"Full Price")*item.getQuantity();
                result.retail+=retail;
                result.discount+=retail-net;
                result.productGst+=item.getLinePaise()-net;
            }
        }
        long base=ShippingPolicy.calculate(result.vp,pickup,charge)*100L;
        int appliedRate=deliveryRate>=0&&deliveryRate<=100?deliveryRate:rate;
        result.deliveryGst=appliedRate>=0?BillingPrice.percent(base,appliedRate):0;
        result.delivery=base+result.deliveryGst;
        result.productGstRate=rate;
        result.deliveryGstRate=appliedRate;
        // A manually configured 0% fee is inclusive, not proof of a 0% tax rate.
        result.deliveryGstIncluded=base>0 && (deliveryRate==0 || appliedRate<0);
        if(base>0 && deliveryRate<0) result.uncertain=true;
        // A single-rate delivery estimate is inferred from the verified product data.
        result.total=result.subtotal+result.delivery;
        return result;
    }
}
