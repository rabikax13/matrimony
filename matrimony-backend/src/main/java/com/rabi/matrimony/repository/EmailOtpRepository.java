package com.rabi.matrimony.repository;

import com.rabi.matrimony.entity.EmailOtpEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface EmailOtpRepository extends JpaRepository<EmailOtpEntity, UUID> {}
