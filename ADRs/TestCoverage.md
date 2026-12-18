# Test Coverage

## Status

Accepted

## Context

EndpointsScenarioSpec tests if every endpoint is called correctly and securely.
Therefore if it is included in the coverage, the other aspects of the endpoint are hidden from
the coverage. This results in false confidence in test coverage, because some tests could be missing.

## Decision

Exclude the EndpointScenarioSpec from test coverage

## Consequences

- More detailed tests about each endpoint are essential to reach the required coverage standard
  - The percentage required is noted in project/scoverageSettings under coverageMinimumStmtTotal
  - For this repo it is set to 84%
- EndpointsScenarioSpec is not included in the coverage

## Stakeholders consulted

- Developers
- QA

## Links to supporting documents

N/A