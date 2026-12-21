# BRAT_TALKER_PACKED_GATE_UP disabled.
#
# The packed gate/up projection rewrite changes the Talker decode graph and
# weight layout. The buffered studio has reported "tts_engine_step: talker
# decode failed" during long synthesis. Keep upstream Qwen's original separate
# gate/up tensors and projections until the optimized path is independently
# validated. This file intentionally applies no source transformations.
