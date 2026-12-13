package com.example.salesmgmt.repository;
import com.example.salesmgmt.entity.MonthlyBeanPriceEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;

public interface MonthlyBeanPriceRepository extends JpaRepository<MonthlyBeanPriceEntity, LocalDate> {}
