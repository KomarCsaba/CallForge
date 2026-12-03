package com.callforge.lead;

import com.callforge.lead.LeadCommands.LeadFilter;
import com.callforge.lead.LeadViews.LeadSummary;
import com.callforge.shared.Page;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.SortField;
import org.jooq.Table;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.jooq.impl.DSL.*;

/**
 * Dynamic lead list queries (filtering, search, sorting) written with jOOQ, which keeps
 * conditional SQL composition type-safe and injection-free.
 */
@Component
class LeadQueries {

    private static final Table<?> L = table(name("leads")).as("l");
    private static final Table<?> C = table(name("companies")).as("c");
    private static final Table<?> K = table(name("contacts")).as("k");

    private static final Field<UUID> L_ID = field(name("l", "id"), UUID.class);
    private static final Field<UUID> L_WS = field(name("l", "workspace_id"), UUID.class);
    private static final Field<UUID> L_COMPANY = field(name("l", "company_id"), UUID.class);
    private static final Field<UUID> L_CONTACT = field(name("l", "primary_contact_id"), UUID.class);
    private static final Field<UUID> L_OWNER = field(name("l", "owner_id"), UUID.class);
    private static final Field<String> L_STATUS = field(name("l", "status"), String.class);
    private static final Field<Short> L_PRIORITY = field(name("l", "priority"), Short.class);
    private static final Field<BigDecimal> L_VALUE = field(name("l", "estimated_value"), BigDecimal.class);
    private static final Field<Boolean> L_DNC = field(name("l", "do_not_contact"), Boolean.class);
    private static final Field<OffsetDateTime> L_NEXT = field(name("l", "next_contact_at"), OffsetDateTime.class);
    private static final Field<OffsetDateTime> L_LAST = field(name("l", "last_contacted_at"), OffsetDateTime.class);
    private static final Field<OffsetDateTime> L_ARCHIVED = field(name("l", "archived_at"), OffsetDateTime.class);
    private static final Field<OffsetDateTime> L_CREATED = field(name("l", "created_at"), OffsetDateTime.class);
    private static final Field<UUID> C_ID = field(name("c", "id"), UUID.class);
    private static final Field<String> C_NAME = field(name("c", "name"), String.class);
    private static final Field<String> C_CITY = field(name("c", "city"), String.class);
    private static final Field<String> C_INDUSTRY = field(name("c", "industry"), String.class);
    private static final Field<String> C_WEBSITE = field(name("c", "website"), String.class);
    private static final Field<UUID> K_ID = field(name("k", "id"), UUID.class);
    private static final Field<String> K_NAME = field(name("k", "full_name"), String.class);

    /** Primary valid phone of the company (correlated subquery, uses ix_phone_numbers_company). */
    private static final Field<String> PHONE = field(
            "(select coalesce(p.e164, p.raw_value) from phone_numbers p where p.company_id = l.company_id "
                    + "order by p.is_valid desc, p.is_primary desc, p.created_at limit 1)", String.class).as("phone");

    private final DSLContext dsl;

    LeadQueries(DSLContext dsl) {
        this.dsl = dsl;
    }

    Page<LeadSummary> search(UUID workspaceId, LeadFilter filter, int page, int size) {
        Condition where = conditions(workspaceId, filter);
        int total = dsl.fetchCount(select(L_ID).from(L).join(C).on(C_ID.eq(L_COMPANY))
                .leftJoin(K).on(K_ID.eq(L_CONTACT)).where(where));
        List<LeadSummary> items = dsl
                .select(L_ID, L_COMPANY, C_NAME, K_NAME, PHONE, C_CITY, C_INDUSTRY, C_WEBSITE, L_STATUS, L_PRIORITY,
                        L_OWNER, L_VALUE, L_DNC, L_NEXT, L_LAST, L_CREATED)
                .from(L).join(C).on(C_ID.eq(L_COMPANY))
                .leftJoin(K).on(K_ID.eq(L_CONTACT))
                .where(where)
                .orderBy(sort(filter))
                .limit(size).offset(page * size)
                .fetch(this::toSummary);
        return new Page<>(items, total, page, size);
    }

    List<UUID> ids(UUID workspaceId, LeadFilter filter) {
        return dsl.select(L_ID).from(L).join(C).on(C_ID.eq(L_COMPANY)).leftJoin(K).on(K_ID.eq(L_CONTACT))
                .where(conditions(workspaceId, filter)).limit(10_000).fetch(L_ID);
    }

    private Condition conditions(UUID workspaceId, LeadFilter f) {
        List<Condition> c = new ArrayList<>();
        c.add(L_WS.eq(workspaceId));
        c.add(f.archived() ? L_ARCHIVED.isNotNull() : L_ARCHIVED.isNull());
        if (f.status() != null) c.add(L_STATUS.eq(f.status().name()));
        if (f.ownerId() != null) c.add(L_OWNER.eq(f.ownerId()));
        if (Boolean.TRUE.equals(f.unassigned())) c.add(L_OWNER.isNull());
        if (f.query() != null && !f.query().isBlank()) {
            String q = f.query().trim();
            String like = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            List<Condition> any = new ArrayList<>();
            any.add(C_NAME.likeIgnoreCase(like));
            any.add(K_NAME.likeIgnoreCase(like));
            any.add(C_CITY.likeIgnoreCase(like));
            String digits = q.replaceAll("\\D", "");
            if (digits.length() >= 4) {
                any.add(exists(selectOne().from(table(name("phone_numbers")).as("pq"))
                        .where(field(name("pq", "company_id"), UUID.class).eq(L_COMPANY))
                        .and(field(name("pq", "e164"), String.class).contains(digits))));
            }
            c.add(or(any));
        }
        return and(c);
    }

    private static List<SortField<?>> sort(LeadFilter f) {
        boolean asc = f.ascending();
        String key = f.sort() == null ? "createdAt" : f.sort();
        SortField<?> primary = switch (key) {
            case "company" -> asc ? C_NAME.asc() : C_NAME.desc();
            case "status" -> asc ? L_STATUS.asc() : L_STATUS.desc();
            case "priority" -> asc ? L_PRIORITY.asc() : L_PRIORITY.desc();
            case "value" -> asc ? L_VALUE.asc().nullsFirst() : L_VALUE.desc().nullsLast();
            case "lastContactedAt" -> asc ? L_LAST.asc().nullsFirst() : L_LAST.desc().nullsLast();
            case "nextContactAt" -> asc ? L_NEXT.asc().nullsLast() : L_NEXT.desc().nullsLast();
            case "city" -> asc ? C_CITY.asc().nullsLast() : C_CITY.desc().nullsLast();
            default -> asc ? L_CREATED.asc() : L_CREATED.desc();
        };
        return List.of(primary, L_ID.asc());
    }

    private LeadSummary toSummary(Record r) {
        OffsetDateTime next = r.get(L_NEXT), last = r.get(L_LAST), created = r.get(L_CREATED);
        return new LeadSummary(r.get(L_ID), r.get(L_COMPANY), r.get(C_NAME), r.get(K_NAME), r.get("phone", String.class),
                r.get(C_CITY), r.get(C_INDUSTRY), r.get(C_WEBSITE), LeadStatus.valueOf(r.get(L_STATUS)),
                r.get(L_PRIORITY), r.get(L_OWNER), r.get(L_VALUE), r.get(L_DNC),
                next == null ? null : next.toInstant(), last == null ? null : last.toInstant(),
                created == null ? null : created.toInstant());
    }
}
