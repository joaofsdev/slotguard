package com.joaofsdev.scheduling.customer.application;

import com.joaofsdev.scheduling.customer.application.port.in.CreateCustomerProfileUseCase;
import com.joaofsdev.scheduling.customer.application.port.out.CustomerRepository;
import com.joaofsdev.scheduling.customer.domain.Customer;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CustomerService implements CreateCustomerProfileUseCase {

    private final CustomerRepository customers;

    public CustomerService(CustomerRepository customers) {
        this.customers = customers;
    }

    @Override
    @Transactional
    public void create(UUID id, String name) {
        customers.insert(new Customer(id, name));
    }
}
