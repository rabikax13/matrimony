package com.rabi.matrimony.repository;

import com.rabi.matrimony.entity.ConsentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ConsentRepository extends JpaRepository<ConsentEntity, UUID> {}
