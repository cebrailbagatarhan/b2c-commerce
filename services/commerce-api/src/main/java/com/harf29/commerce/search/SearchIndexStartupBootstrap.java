package com.harf29.commerce.search;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(20)
@ConditionalOnProperty(
    prefix = "search.index",
    name = "rebuild-on-start",
    havingValue = "true"
)
public class SearchIndexStartupBootstrap implements ApplicationRunner {
    private final SearchIndexRebuildService rebuild;

    public SearchIndexStartupBootstrap(SearchIndexRebuildService rebuild) {
        this.rebuild = rebuild;
    }

    @Override
    public void run(ApplicationArguments args) {
        rebuild.rebuild();
    }
}
