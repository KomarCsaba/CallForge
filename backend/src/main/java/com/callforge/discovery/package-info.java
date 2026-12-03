/**
 * Lead discovery: searching licensed business directories for prospects, filtering out companies that
 * are already leads, technical website analysis (reachability, HTTPS, mobile readiness, outdated
 * technology) for segmentation, and importing chosen results as leads with their source recorded.
 * Directories sit behind {@link com.callforge.discovery.BusinessDirectory}; one without an API key is
 * not offered. Every search is logged with its source and criteria.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Lead discovery")
package com.callforge.discovery;
