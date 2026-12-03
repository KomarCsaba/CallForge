package com.callforge.shared;

import java.util.List;

/** Simple offset pagination envelope used by list endpoints. */
public record Page<T>(List<T> items, long total, int page, int size) {
}
