package com.joaofsdev.scheduling.customer.adapter.out.persistence;

import com.joaofsdev.scheduling.customer.application.port.out.CustomerRepository;
import com.joaofsdev.scheduling.customer.domain.Customer;
import org.springframework.stereotype.Component;

@Component
class CustomerPersistenceAdapter implements CustomerRepository {

    private final CustomerJpaRepository repository;

    CustomerPersistenceAdapter(CustomerJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public void insert(Customer customer) {
        repository.save(CustomerJpaEntity.fromDomain(customer));
    }
}
