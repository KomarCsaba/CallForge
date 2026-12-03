/**
 * Subscription plans and Stripe billing: Checkout for upgrades, the Customer Portal for payment methods,
 * invoices and cancellation, and signed webhooks that mirror the subscription into {@code subscriptions}.
 * Implements {@link com.callforge.shared.PlanLimits}. Without Stripe keys billing is off and nothing is limited.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Billing")
package com.callforge.billing;
