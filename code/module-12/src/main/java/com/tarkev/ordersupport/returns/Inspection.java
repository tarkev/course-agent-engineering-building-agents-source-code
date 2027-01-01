package com.tarkev.ordersupport.returns;

/** An inspector's decision on a returned item. A rejection carries a note for the support team. */
public record Inspection(String inspectorId, boolean approved, String note) {
}
