package com.org.graphql.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The caller writes the query, so the server has to limit what one request may cost.
 * Spring Boot adds every Instrumentation bean to the GraphQL engine. Both limits leave room
 * for GraphiQL's introspection query.
 */
@Configuration
public class GraphQlLimitsConfig {

    /**
     * @param maxDepth  how deep a query may be nested: authors → posts → author → posts → … never ends by itself
     * @param maxFields how many fields a query may ask for in all, with every alias and every use of a fragment
     */
    @Bean
    public QueryLimitsInstrumentation queryLimits(
            @Value("${graphql.limits.max-depth:20}") int maxDepth,
            @Value("${graphql.limits.max-complexity:300}") int maxFields) {
        return new QueryLimitsInstrumentation(maxDepth, maxFields);
    }
}
