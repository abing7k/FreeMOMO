# FreeMOMO memory algorithm

## Public research basis

The engine in `Android/algorithm/` independently implements the DHP memory-state model and SSP-MMC scheduling method published by MaiMemo's research team. The source reference is [maimemo/SSP-MMC](https://github.com/maimemo/SSP-MMC), especially `model/utils.py` and `algo/main.cpp`. See [`THIRD_PARTY_NOTICES.md`](../THIRD_PARTY_NOTICES.md) for the MIT notice and paper citation.

This is an implementation of the public research method. FreeMOMO does not include the research dataset, the upstream HLR trained weights, or any private commercial client data. FreeMOMO's added feedback and personalization rules are identified separately below.

## DHP state transitions

Let `h` be the half-life in days, `d` the difficulty in `1..18`, and `p = 2^(-Δt/h)` the predicted recall probability.

Initial half-life:

```text
p₀ = max(0.925 - 0.05d, 0.025)
h₀ = -1 / log₂(p₀)
```

After successful recall:

```text
h′ = h × (1 + exp(3.81) × d^(-0.534) × h^(-0.127) × (1-p)^0.97)
```

After forgetting:

```text
h′ = exp(-0.041) × d^(-0.041) × h^0.377 × (1-p)^(-0.227)
d′ = min(d + 2, 18)
```

These equations use the published coefficients. The implementation bounds values for numerical safety. A first learning event initializes the half-life with `h₀`; it does not apply a second recall transition to that initial state.

## SSP-MMC interval policy

The policy solver uses difficulty states `1..18`, a geometric half-life grid with base `1.05`, recall cost `3`, forgetting cost `9`, and the interval search boundary from the upstream solver. It evaluates the expected cost of recall and forgetting transitions and updates the policy with Bellman value iteration. The Kotlin solver caps iterations and stops after convergence to make policy generation practical on-device.

With default settings (`targetRetention = 0.86`, personal factor `1.0`), recognized words use the SSP-MMC policy interval. A mastered-word recheck interval and user-selected scheduling preferences are application-level rules.

## FreeMOMO additions

The upstream DHP transitions are binary. FreeMOMO adds a “Vague” response mapped between remembered and forgotten feedback, same-session requeue for Vague/Forgot, user-controlled target retention, and an optional personal memory factor. These additions are not part of the upstream SSP-MMC paper. DHP matches the published transitions when the personal factor is `1.0`.
