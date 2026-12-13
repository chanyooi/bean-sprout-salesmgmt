package com.example.salesmgmt.service;

import com.example.salesmgmt.domain.BeanType;
import com.example.salesmgmt.entity.MonthlyBeanPriceEntity;
import com.example.salesmgmt.repository.MonthlyBeanPriceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;

@Service
public class MonthlyBeanPriceService {
    private final MonthlyBeanPriceRepository repository;
    public MonthlyBeanPriceService(MonthlyBeanPriceRepository repository) { this.repository = repository; }

    public record Prices(BigDecimal large, BigDecimal medium, BigDecimal small, BigDecimal mung) {
        public BigDecimal price(BeanType type) {
            return switch (type) {
                case LARGE -> large;
                case MEDIUM -> medium;
                case SMALL -> small;
                case MUNG -> mung;
            };
        }
    }
    @Transactional(readOnly = true)
    public Prices get(YearMonth month) {
        return repository.findById(month.atDay(1))
                .map(p -> new Prices(p.getLargePrice(), p.getMediumPrice(), p.getSmallPrice(), p.getMungPrice()))
                .orElseGet(() -> new Prices(new BigDecimal("4200"), new BigDecimal("4200"), new BigDecimal("3800"), new BigDecimal("5000")));
    }
    @Transactional
    public void save(YearMonth month, BigDecimal large, BigDecimal medium, BigDecimal small, BigDecimal mung) {
        repository.save(new MonthlyBeanPriceEntity(month.atDay(1), validate(large), validate(medium), validate(small), validate(mung)));
    }
    private BigDecimal validate(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 || amount.compareTo(new BigDecimal("1000000")) > 0)
            throw new IllegalArgumentException("콩 kg당 단가는 0원 초과, 100만원 이하여야 합니다.");
        return amount.setScale(2, RoundingMode.HALF_UP);
    }
}
