# ADR 0001 – Modular monolith with Spring Modulith

**Status:** accepted

## Context
A small team is building a multi-tenant CRM with closely related domains: leads, campaigns, calling and
follow-ups. Microservices would add network hops, distributed transactions and deployment
overhead long before the load needs them. The target scale is hundreds of reps
making 100–200 calls a day, which is a few calls per second.

## Decision
Ship one Spring Boot application. Each domain is a Spring Modulith application module with a
small public API, and modules talk through events stored in a transactional outbox
(`event_publication`). `ModularityTest` enforces the boundaries in CI.

## Consequences
* One deployable, one database, local transactions.
* A module can be extracted later along its event boundaries if a real need appears.
* Discipline is enforced by tests rather than by the network.
