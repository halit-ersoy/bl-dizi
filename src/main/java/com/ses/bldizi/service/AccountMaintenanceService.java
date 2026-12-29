package com.ses.bldizi.service;

import com.ses.bldizi.repository.PersonRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class AccountMaintenanceService {

    private static final Logger logger = LoggerFactory.getLogger(AccountMaintenanceService.class);
    private final PersonRepository personRepository;

    public AccountMaintenanceService(PersonRepository personRepository) {
        this.personRepository = personRepository;
    }

    @Scheduled(fixedRate = 900000)
    public void finalizeExpiredDeletedAccounts() {
        try {
            int finalized = personRepository.finalizeExpiredDeletedAccounts();
            if (finalized > 0) {
                logger.info("Finalized {} deleted accounts whose 3-day recovery window expired.", finalized);
            }
        } catch (Exception e) {
            logger.error("Error occurred while finalizing expired deleted accounts: {}", e.getMessage(), e);
        }
    }
}
