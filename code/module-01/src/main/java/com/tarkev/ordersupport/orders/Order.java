package com.tarkev.ordersupport.orders;

import java.time.LocalDate;

public record Order(String id, String customerId, String status, LocalDate expectedDelivery) {
}
