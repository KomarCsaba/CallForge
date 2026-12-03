package com.callforge.proposal;

import org.jspecify.annotations.Nullable;

/** Who acted on the public page, kept with acceptance and rejection as evidence. */
record ClientInfo(@Nullable String ip, @Nullable String userAgent) {
}
