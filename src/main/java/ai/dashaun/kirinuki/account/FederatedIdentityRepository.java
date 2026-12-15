package ai.dashaun.kirinuki.account;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface FederatedIdentityRepository extends JpaRepository<FederatedIdentity, UUID> {
    Optional<FederatedIdentity> findByRegistrationIdAndSubject(String registrationId, String subject);
}
