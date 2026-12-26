#!/bin/bash
# Include only runtime sources, the two fictional examples and service definitions.
set -euo pipefail
cd "$(dirname "$0")/.."
export COPYFILE_DISABLE=1
tar --no-xattrs -czf - --exclude='__pycache__' --exclude='*.pyc' --exclude='.DS_Store' --exclude='._*' app demo.jpg demo-hand.mp4 requirements.txt deploy/{install-beta.sh,beta.env,meijian-beta.service,meijian-gateway.service,meijian-portraits.service,nginx-beta.conf}
