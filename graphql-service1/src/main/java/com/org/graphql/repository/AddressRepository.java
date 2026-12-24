package com.org.graphql.repository;

import com.org.graphql.entity.Address;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface AddressRepository extends JpaRepository<Address, Long> {

    @Query("SELECT a FROM Student s JOIN s.address a WHERE s.id = :studentId")
    Optional<Address> findByStudentId(Long studentId);
}
