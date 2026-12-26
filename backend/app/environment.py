"""Process-wide switches. Changing the service mode requires a restart."""

import os

MODE = os.getenv("ILOVEYOU_ENV", "development")
DEVELOPMENT = MODE == "development"
BETA = MODE == "beta"
DEMO_ENABLED = DEVELOPMENT or BETA

# In beta these rules run on the server, not offline on the phone.
RULE_SOURCE = "规则" if BETA else "本地"
