# BitNet CPU micro-batch benchmark

The app's CPU benchmark compares prompt micro-batch sizes while holding the measured phone profile constant:

- Model: Microsoft BitNet b1.58 2B4T IQ2_BN
- Context: 1536
- Temperature: 0.7
- Prompt threads: 4
- Generation threads: 2
- Reply budget: 56 tokens
- Prompt: fixed solar-panel explanation prompt
- Warm-up: one short reply before each measured sample
- Micro-batch candidates: 64, 128, and 256

The benchmark also reports CPU topology detected by llmedge and the library's recommended prompt/generation batch sizes. It does not change the normal chat configuration automatically.

## Current device baseline

The best repeated CPU result supplied by the device owner is approximately 2.42–2.47 generated tokens/second with 4 prompt threads and 2 generation threads. This is a device measurement, not a CI benchmark.

## Interpretation

Compare the three candidates on the same phone after it has cooled. Repeat the run if one result is unexpectedly slow. Keep the current 128 micro-batch default unless a different value wins consistently without memory errors or a noticeable quality regression.

## Native backend notes

The llmedge native build at the dependency's inspected source revision includes an ARM64 baseline plus tuned ARMv8.2 FP16/DOTPROD and ARMv8.4 FP16/DOTPROD/I8MM library variants. The app currently consumes the prebuilt Maven artifact, so this app-only experiment does not modify or rebuild those native kernels.

N-gram speculative decoding is not exposed by the app's current TextModelOptions facade. Do not label ordinary batching or multiple threads as speculative decoding.