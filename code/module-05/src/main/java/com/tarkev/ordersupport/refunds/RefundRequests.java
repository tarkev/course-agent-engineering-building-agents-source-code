package com.tarkev.ordersupport.refunds;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class RefundRequests {
    private final List<RefundRequest> requests = new CopyOnWriteArrayList<>();

    public void add(RefundRequest request) {
        requests.add(request);
    }

    public List<RefundRequest> all() {
        return List.copyOf(requests);
    }
}
