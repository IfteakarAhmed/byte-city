package com.goldenhour.engine;

import com.goldenhour.city.NewAction;

/** An action that should exist. The key makes it exist once per run and case. */
public record Intent(String key, NewAction action) {
}
