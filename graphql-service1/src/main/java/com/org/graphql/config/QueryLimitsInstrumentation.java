package com.org.graphql.config;

import graphql.ExecutionResult;
import graphql.execution.AbortExecutionException;
import graphql.execution.ExecutionContext;
import graphql.execution.instrumentation.InstrumentationContext;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters;
import graphql.language.Field;
import graphql.language.FragmentDefinition;
import graphql.language.FragmentSpread;
import graphql.language.InlineFragment;
import graphql.language.Selection;
import graphql.language.SelectionSet;
import lombok.RequiredArgsConstructor;

import java.util.HashMap;
import java.util.Map;

/**
 * Refuses a query that is nested too deeply or asks for too many fields, before the first resolver runs.
 *
 * <p>graphql-java's own MaxQueryComplexityInstrumentation counts the fields of a fragment only once, however
 * often the fragment is used (seen with 25.1), so a short query could still cause thousands of calls.
 * Here every use counts.
 */
@RequiredArgsConstructor
public class QueryLimitsInstrumentation extends SimplePerformantInstrumentation {

    private final int maxDepth;
    private final int maxFields;

    private record Cost(int depth, long fields) {
    }

    @Override
    public InstrumentationContext<ExecutionResult> beginExecuteOperation(
            InstrumentationExecuteOperationParameters parameters, InstrumentationState state) {
        ExecutionContext context = parameters.getExecutionContext();
        Cost cost = cost(context.getOperationDefinition().getSelectionSet(), context.getFragmentsByName(), new HashMap<>());
        if (cost.depth() > maxDepth) {
            throw new AbortExecutionException("maximum query depth exceeded " + cost.depth() + " > " + maxDepth);
        }
        if (cost.fields() > maxFields) {
            throw new AbortExecutionException("maximum query complexity exceeded " + cost.fields() + " > " + maxFields);
        }
        return super.beginExecuteOperation(parameters, state);
    }

    /** {@code known} holds the fragments already measured, so fragments inside fragments stay cheap to check. */
    private Cost cost(SelectionSet selections, Map<String, FragmentDefinition> fragments, Map<String, Cost> known) {
        int depth = 0;
        long fields = 0;
        if (selections != null) {   // null for a field without { … }
            for (Selection<?> selection : selections.getSelections()) {
                Cost cost = switch (selection) {
                    case Field field -> {
                        Cost inner = cost(field.getSelectionSet(), fragments, known);
                        yield new Cost(inner.depth() + 1, inner.fields() + 1);
                    }
                    case InlineFragment inline -> cost(inline.getSelectionSet(), fragments, known);
                    case FragmentSpread spread -> {
                        Cost inner = known.get(spread.getName());
                        if (inner == null) {
                            inner = cost(fragments.get(spread.getName()).getSelectionSet(), fragments, known);
                            known.put(spread.getName(), inner);
                        }
                        yield inner;
                    }
                    default -> throw new IllegalStateException("Unknown selection: " + selection);
                };
                depth = Math.max(depth, cost.depth());
                fields = Math.min(fields + cost.fields(), Integer.MAX_VALUE);   // fragments can multiply without end
            }
        }
        return new Cost(depth, fields);
    }
}
