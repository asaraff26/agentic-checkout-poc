package io.github.asaraff26.checkout.steps;

import io.github.asaraff26.checkout.decisions.Kind;
import io.github.asaraff26.checkout.decisions.Question;
import io.github.asaraff26.checkout.domain.CartLine;
import io.github.asaraff26.checkout.domain.Order;
import io.github.asaraff26.checkout.services.Catalog;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Step 8: recommendations. The strongest AI candidate in the flow.
 *
 * <p>The existing recommender produces a shortlist. Version B re-ranks it with one Score question
 * per candidate; version A keeps the recommender's own order. The result is a list of SKUs: a page
 * shows it to a person, the agent door returns it as data.
 */
public final class S8Recommendations implements Step {

    private static final Map<String, String> SCALE = new LinkedHashMap<>();

    static {
        SCALE.put("0", "irrelevant");
        SCALE.put("1", "weak fit");
        SCALE.put("2", "plausible");
        SCALE.put("3", "good fit");
        SCALE.put("4", "obvious next purchase");
    }

    @Override
    public String name() {
        return "8_recommendations";
    }

    @Override
    public String run(Order order, StepContext ctx) {
        List<String> shortlist = new ArrayList<>(ctx.services.recommender.shortlist(order));
        Map<String, Question> questions = new LinkedHashMap<>();
        for (String sku : shortlist) {
            questions.put("rec:" + sku, new Question(Kind.SCORE,
                    "How well does '" + Catalog.get(sku).name() + "' fit this customer's order?", SCALE));
        }
        List<String> bought = order.request.lines().stream().map(CartLine::name).toList();
        var result = ctx.ask("The customer just bought: " + bought + ".", questions, Map.of("bought", bought));
        result.ifPresent(r -> shortlist.sort(
                Comparator.comparingDouble((String sku) -> -r.answers().get("rec:" + sku).asDouble())));
        order.recommendations = List.copyOf(
                shortlist.subList(0, Math.min(ctx.settings.recommendationCount(), shortlist.size())));
        return result.isPresent() ? "re-ranked by ai" : "recommender order";
    }
}
