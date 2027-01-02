# Next for the intake backend

- Coordinate the collector cutover with HandNavigate. Set the intake token in Supabase function secrets and the collector's server configuration.
- Deploy intake and verify rejection of requests without a valid token. Verify a valid collect, report and delivery cycle before moving the collector off its current route.

[Backend status](status/backend.md) · [Intake contract](../contracts/intake.json)
