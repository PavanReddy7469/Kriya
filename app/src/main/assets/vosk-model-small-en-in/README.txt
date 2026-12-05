Vosk Small English Model Directory
==================================

Place the unpacked Vosk small English model (e.g. `vosk-model-small-en-in-0.4` or
`vosk-model-small-en-us-0.15`, Apache-2.0 licensed) directly inside this folder:

  app/src/main/assets/vosk-model-small-en-in/
    am/final.mdl
    conf/mfcc.conf
    conf/model.conf
    graph/HCLr.fst
    graph/Gr.fst
    graph/phones/word_boundary.int
    ivector/...

Download from: https://alphacephei.com/vosk/models

Alternatively, for local testing without rebuilding the APK, push the unpacked
model directory to the device at:
  /sdcard/Android/data/com.pavan.kriya/files/vosk-model/
