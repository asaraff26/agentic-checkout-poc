package io.github.asaraff26.checkout;

import io.github.asaraff26.checkout.domain.Channel;
import io.github.asaraff26.checkout.domain.Order;
import io.github.asaraff26.checkout.domain.OrderStatus;
import io.github.asaraff26.checkout.domain.StepRecord;
import io.github.asaraff26.checkout.domain.Version;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Run synthetic orders through the checkout and print the scorecard.
 *
 * <pre>
 *   mvn -q compile exec:java -Dexec.args="500 B"
 *   mvn -q compile exec:java -Dexec.args="500 A"
 * </pre>
 */
public final class Simulation {

    /** @param perStep step name to {calls, tokensIn, fallbacks} */
    public record Scorecard(int orders, double agentShare, double confirmedRate, double reviewRate,
                            double fraudPrecision, double fraudRecall, double tokensInPerOrder,
                            double tokensOutPerOrder, double costPerOrder, Map<String, int[]> perStep) {
    }

    private Simulation() {
    }

    public static Scorecard run(int orders, Version version, long seed, Settings base) {
        Settings settings = base.withVersion(version);
        CheckoutOrchestrator orchestrator = new CheckoutOrchestrator(settings);
        List<Order> results = new ArrayList<>();
        List<Boolean> labels = new ArrayList<>();
        for (Synthetic.Labeled labeled : Synthetic.makeOrders(orders, settings, seed)) {
            results.add(orchestrator.run(labeled.request()));
            labels.add(labeled.fraud());
        }

        int agent = 0, confirmed = 0, review = 0, flagged = 0, truePositives = 0, totalFraud = 0;
        long tokensIn = 0, tokensOut = 0;
        Map<String, int[]> perStep = new TreeMap<>();
        for (int i = 0; i < results.size(); i++) {
            Order order = results.get(i);
            boolean fraud = labels.get(i);
            boolean stopped = order.status == OrderStatus.DECLINED || order.status == OrderStatus.IN_REVIEW;
            agent += order.request.channel() == Channel.AGENT ? 1 : 0;
            confirmed += order.status == OrderStatus.CONFIRMED ? 1 : 0;
            review += order.status == OrderStatus.IN_REVIEW ? 1 : 0;
            flagged += stopped ? 1 : 0;
            truePositives += stopped && fraud ? 1 : 0;
            totalFraud += fraud ? 1 : 0;
            tokensIn += order.tokensIn();
            tokensOut += order.tokensOut();
            for (StepRecord record : order.trace) {
                if (record.aiUsed()) {
                    int[] row = perStep.computeIfAbsent(record.step(), step -> new int[3]);
                    row[0]++;
                    row[1] += record.tokensIn();
                    row[2] += record.aiFallback() ? 1 : 0;
                }
            }
        }
        double n = results.size();
        double cost = (tokensIn * settings.priceInPerMillion() + tokensOut * settings.priceOutPerMillion()) / 1e6;
        return new Scorecard(results.size(), agent / n, confirmed / n, review / n,
                flagged == 0 ? 0 : (double) truePositives / flagged,
                totalFraud == 0 ? 0 : (double) truePositives / totalFraud,
                tokensIn / n, tokensOut / n, cost / n, perStep);
    }

    public static void main(String[] args) {
        int orders = args.length > 0 ? Integer.parseInt(args[0]) : 500;
        Version version = args.length > 1 ? Version.valueOf(args[1].toUpperCase()) : Version.B;
        Settings settings = Settings.fromEnv();
        Scorecard card = run(orders, version, 7, settings);

        System.out.printf("Version %s, %d synthetic orders, decision backend: %s%n", version, card.orders(), settings.decisionBackend());
        System.out.printf("  agent share          %.1f%%%n", card.agentShare() * 100);
        System.out.printf("  confirmed            %.1f%%%n", card.confirmedRate() * 100);
        System.out.printf("  held for review      %.1f%%%n", card.reviewRate() * 100);
        System.out.printf("  fraud precision      %.1f%%%n", card.fraudPrecision() * 100);
        System.out.printf("  fraud recall         %.1f%%%n", card.fraudRecall() * 100);
        System.out.printf("  tokens in / order    %.0f%n", card.tokensInPerOrder());
        System.out.printf("  tokens out / order   %.0f%n", card.tokensOutPerOrder());
        System.out.printf("  cost / order         $%.7f%n", card.costPerOrder());
        System.out.printf("  cost / 1M orders     $%,.2f%n", card.costPerOrder() * 1e6);
        card.perStep().forEach((step, row) -> System.out.printf(
                "  %-22s %d AI calls, %.0f tokens in per call, %d fallbacks%n",
                step, row[0], row[1] / (double) Math.max(row[0], 1), row[2]));
        if (settings.decisionBackend().equals("stub")) {
            System.out.println("  note: stub backend. Token counts are estimates and fraud scores are rules, not a model.");
        }
    }
}
