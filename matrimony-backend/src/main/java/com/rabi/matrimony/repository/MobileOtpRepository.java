package com.rabi.matrimony.repository;

import com.rabi.matrimony.entity.MobileOtpEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface MobileOtpRepository extends JpaRepository<MobileOtpEntity, UUID> {}
