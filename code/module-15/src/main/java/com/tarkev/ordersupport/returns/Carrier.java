package com.tarkev.ordersupport.returns;

/** The parcel carrier's label service: a side effect outside the shop, keyed so that asking twice gives one label. */
public interface Carrier {
    /** Issues a return label for the order, or returns the label already issued under this key. */
    String issueLabel(String key, String orderId);

    /**
     * Voids the label issued under the key, if there is one; voiding twice, or a key with no label, does nothing. A
     * carrier that cannot void labels refuses, rather than pretending it did.
     */
    default void voidLabel(String key) {
        throw new UnsupportedOperationException("this carrier cannot void labels");
    }
}
