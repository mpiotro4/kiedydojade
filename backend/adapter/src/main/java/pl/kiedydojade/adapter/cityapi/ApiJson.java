package pl.kiedydojade.adapter.cityapi;

import tools.jackson.databind.json.JsonMapper;

/** The JSON reader shared by the city API adapters. */
public final class ApiJson {
    public static final JsonMapper MAPPER = JsonMapper.builder().build();

    private ApiJson() {}
}
