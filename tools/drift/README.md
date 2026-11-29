# Schema drift check

A developer tool, never shipped. It fetches OpenRouter's public catalog (`GET /models`) and the endpoints of one chat
model, reads both with the app's own `OpenRouterJson` and DTOs from `core/network`, and fails when they no longer fit:

- a model or the endpoints response the app cannot decode (one such model fails the whole catalog page in the app);
- a field the app reads that fewer than half the models still send;
- a `supported_parameters` name with no `ModelParameter.Known` entry, or a reasoning effort outside `ReasoningEffort.All`;
- no model left that serves `/api/v1/chat/completions`.

New fields never count: OpenRouter's [versioning policy](https://openrouter.ai/docs/api_reference/versioning) lets it add
them at any time, and the app ignores them. Prices the app shows as unknown are noted, not failed.

```sh
./gradlew :tools:drift:run
```

It needs no API key. It exits 0 with no drift, 1 on drift and 2 when OpenRouter cannot be read. The weekly job in
`.github/workflows/schema-drift.yml` runs it on Monday mornings, and on demand from the Actions tab.
