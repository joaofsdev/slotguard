package com.joaofsdev.scheduling.customer.adapter.out.persistence;

import com.joaofsdev.scheduling.customer.domain.Customer;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "customer")
class CustomerJpaEntity {

    @Id
    private UUID id;

    @Column(nullable = false, length = 120)
    private String name;

    protected CustomerJpaEntity() {
        // required by JPA
    }

    static CustomerJpaEntity fromDomain(Customer customer) {
        CustomerJpaEntity entity = new CustomerJpaEntity();
        entity.id = customer.id();
        entity.name = customer.name();
        return entity;
    }
}
