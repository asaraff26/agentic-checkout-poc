# LinkedIn post: Agents in the Wild, Part 2

> Copied from the working doc on 2026-12-07. Points readers to the [LinkedIn article](part2-linkedin-article.md).

Does every software design need an AI agent now?

In Part 2 of Agents in the Wild, I took a legacy 8-step e-commerce checkout and tried to make it AI-native, one step at a time. Every step faced the same scorecard: accuracy, cost, speed, and what happens when the AI fails.

The result: AI earned its place in only a few cases.

- Fraud check: yes, as a hybrid. Narrow questions like "do these details look like one real person?" beat the broad "is this fraud?", at roughly $38 per million orders.
- Address check: no. A normal lookup API already does the job.
- Recommendations: likely hybrid, but only for new shoppers and new products.
- Everything else: rules and plain code. Cheaper, faster, easier to audit.

Three lessons:

1. Design the legacy version first. Its rules become the baseline, the fallback and the test harness.
2. Let AI judge; let code decide.
3. Token cost is a lower bound.

Next: can one agent run all eight steps inside a harness of the existing code?

Full article: [link to the LinkedIn article]

#AgenticAI #SoftwareArchitecture #Ecommerce #AIEngineering
