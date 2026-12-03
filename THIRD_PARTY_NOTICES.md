# Third-Party Notices and Algorithm Acknowledgments

## MaiMemo SSP-MMC research project

FreeMOMO's independently written Kotlin/JVM memory engine is based on the public DHP and SSP-MMC research methods in [maimemo/SSP-MMC](https://github.com/maimemo/SSP-MMC). The upstream repository describes SSP-MMC as a spaced-repetition scheduling algorithm used in MaiMemo and publishes research code associated with the KDD 2022 paper. FreeMOMO uses the published DHP transition equations and Bellman policy formulation as its core research basis. The source snapshot inspected for this implementation was upstream revision [`89a1423a8ac102cc85742f184177960c87837302`](https://github.com/maimemo/SSP-MMC/tree/89a1423a8ac102cc85742f184177960c87837302).

The FreeMOMO implementation is written independently in Kotlin. The upstream repository's C++ solver and Python DHP formulas are the implementation references. FreeMOMO's three-level “Known / Vague / Forgot” adapter, same-day requeue behavior, user preferences, and personal memory factor are FreeMOMO additions. The public repository does not establish that these additions or FreeMOMO's default settings match MaiMemo's current commercial client configuration.

**Thank you to MaiMemo, Inc. for releasing the SSP-MMC research code under the MIT License, and to Junyao Ye, Jingyong Su, and Yilong Cao for the research.**

Preferred citation:

> Junyao Ye, Jingyong Su, and Yilong Cao. 2022. A Stochastic Shortest Path Algorithm for Optimizing Spaced Repetition Scheduling. In *Proceedings of the 28th ACM SIGKDD Conference on Knowledge Discovery and Data Mining*, 4381–4390. DOI: [10.1145/3534678.3539081](https://doi.org/10.1145/3534678.3539081).

The upstream repository README asks users of its software and data to cite this publication. FreeMOMO does not include the upstream 220-million-event research dataset.

### Upstream MIT License

```text
MIT License

Copyright (c) 2022 MaiMemo

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Bundled Kokoro model and speech runtime

- [Kokoro-82M](https://huggingface.co/hexgrad/Kokoro-82M) weights and voice embeddings are distributed under Apache-2.0. The app uses the [Sherpa-ONNX INT8 conversion](https://huggingface.co/csukuangfj/kokoro-int8-multi-lang-v1_0) with the English (US and GB) lexicons. The ONNX weights and the two selected embeddings are unchanged. The build replaces unused embeddings with zeros at their existing indices and creates indexes for the lexicons.
- [Sherpa-ONNX v2.0.3](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.3) is distributed under Apache-2.0. Its Android runtime includes [ONNX Runtime](https://github.com/microsoft/onnxruntime), distributed under the MIT license.
- The APK includes license and runtime notices under `assets/licenses/`, along with the model package's license in `assets/kokoro-v1-int8/`.

## Acknowledgments

Thanks to the [Kokoro](https://github.com/hexgrad/kokoro) and [Sherpa-ONNX](https://github.com/k2-fsa/sherpa-onnx) contributors for making local speech synthesis available, and to [MaiMemo and the SSP-MMC authors](https://github.com/maimemo/SSP-MMC) for sharing their memory scheduling research.
