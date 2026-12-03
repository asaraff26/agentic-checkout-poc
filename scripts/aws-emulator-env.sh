# Point this shell's AWS SDKs at a running AWS Emulator, then select the DynamoDB stores.
#
#   aws-emulator --telemetry off          # in another terminal (default port 9297)
#   source scripts/aws-emulator-env.sh    # optional argument: the emulator's port
#
# Values follow the AWS Emulator user guide ("Pointing your AWS SDK"). The emulator writes
# fresh credentials and a CA certificate to ~/.aws/emulator/<port>/ every time it starts.
# Real AWS credential variables are unset, so nothing in this shell can reach a real account.

_emu_port="${1:-9297}"
_emu_dir="$HOME/.aws/emulator/$_emu_port"
if [ ! -f "$_emu_dir/ca.pem" ]; then
    echo "aws-emulator-env: $_emu_dir/ca.pem not found; is aws-emulator running on port $_emu_port?" >&2
    return 1 2>/dev/null || exit 1
fi

export AWS_ENDPOINT_URL="https://127.0.0.1:$_emu_port"
export AWS_SHARED_CREDENTIALS_FILE="$_emu_dir/emulator_credentials"
export AWS_CONFIG_FILE="$_emu_dir/config"
export AWS_CA_BUNDLE="$_emu_dir/ca.pem"
export AWS_EC2_METADATA_DISABLED=true
export AWS_DISABLE_HOST_PREFIX_INJECTION=true
export AWS_REGION=us-east-1
export AWS_DEFAULT_REGION=us-east-1
unset AWS_ACCESS_KEY_ID AWS_SECRET_ACCESS_KEY AWS_SESSION_TOKEN AWS_PROFILE

export STORE_BACKEND=dynamodb
echo "AWS SDKs -> AWS Emulator at $AWS_ENDPOINT_URL; STORE_BACKEND=dynamodb"
unset _emu_port _emu_dir
