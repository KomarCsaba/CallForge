package com.callforge.lead;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface CompanyRepository extends JpaRepository<Company, UUID> {
    Optional<Company> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    @Query("select lower(c.name) from Company c where c.workspaceId = ?1")
    List<String> findAllNamesLower(UUID workspaceId);
}

interface ContactRepository extends JpaRepository<Contact, UUID> {
    List<Contact> findByCompanyIdOrderByCreatedAt(UUID companyId);

    Optional<Contact> findByIdAndCompanyId(UUID id, UUID companyId);
}

interface PhoneNumberRepository extends JpaRepository<PhoneNumber, UUID> {
    List<PhoneNumber> findByCompanyIdOrderByPrimaryDescCreatedAtAsc(UUID companyId);

    @Query("select p.e164 from PhoneNumber p where p.workspaceId = ?1 and p.e164 is not null")
    List<String> findAllE164(UUID workspaceId);

    @Query("select p from PhoneNumber p where p.workspaceId = ?1 and p.e164 = ?2")
    List<PhoneNumber> findByE164(UUID workspaceId, String e164);
}

interface LeadRepository extends JpaRepository<Lead, UUID> {
    Optional<Lead> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    List<Lead> findByWorkspaceIdAndIdIn(UUID workspaceId, Collection<UUID> ids);

    @org.springframework.data.jpa.repository.Query("""
            select l.id, c.name from Lead l, Company c
             where c.id = l.companyId and l.workspaceId = :workspaceId and l.id in :ids
            """)
    List<Object[]> companyNames(UUID workspaceId, Collection<UUID> ids);
}

interface LeadStatusChangeRepository extends JpaRepository<LeadStatusChange, UUID> {
}

interface SuppressionRepository extends JpaRepository<SuppressionEntry, UUID> {
    boolean existsByWorkspaceIdAndE164(UUID workspaceId, String e164);

    @Modifying
    @Query(value = """
            insert into suppression_entries (id, workspace_id, e164, reason, created_by, created_at)
            values (?1, ?2, ?3, ?4, ?5, now()) on conflict (workspace_id, e164) do nothing
            """, nativeQuery = true)
    void insertIfAbsent(UUID id, UUID workspaceId, String e164, String reason, UUID createdBy);
}
