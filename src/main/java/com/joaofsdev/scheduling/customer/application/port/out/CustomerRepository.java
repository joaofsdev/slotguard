package com.joaofsdev.scheduling.customer.application.port.out;

import com.joaofsdev.scheduling.customer.domain.Customer;

public interface CustomerRepository {

    void insert(Customer customer);
}
