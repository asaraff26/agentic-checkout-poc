package io.github.asaraff26.checkout.steps;

import io.github.asaraff26.checkout.decisions.Kind;
import io.github.asaraff26.checkout.decisions.Question;
import io.github.asaraff26.checkout.domain.Order;

import java.util.List;
import java.util.Map;

/**
 * Step 7: confirmation email. Code; AI may pick the template variant.
 *
 * <p>Runs after the order is confirmed and never rolls it back. The email goes to the human on
 * both front doors.
 * TODO: retry asynchronously on failure; optional generated personal line (needs a writing model).
 */
public final class S7Email implements Step {

    static final Map<String, Question> QUESTIONS = Map.of("email_variant", new Question(Kind.CHOICE,
            "Which confirmation email fits this order best?", Map.of(
            "standard", "Regular order confirmation.",
            "first_order", "Welcome note for a first-time customer.",
            "subscription", "Explains billing dates for a new plan.")));

    @Override
    public String name() {
        return "7_email";
    }

    @Override
    public String run(Order order, StepContext ctx) {
        var request = order.request;
        List<String> tags = request.lines().stream().flatMap(line -> line.tags().stream()).distinct().sorted().toList();
        int orderCount = request.customer().orderCount();
        String state = "Customer with " + orderCount + " earlier orders bought items tagged " + tags + ".";
        order.emailVariant = ctx.ask(state, QUESTIONS, Map.of("order_count", orderCount, "tags", tags))
                .map(result -> result.answers().get("email_variant").asString())
                .orElse("standard");
        ctx.services.email.send(request.customer().email(), order.emailVariant, order.id);
        return order.emailVariant;
    }
}
