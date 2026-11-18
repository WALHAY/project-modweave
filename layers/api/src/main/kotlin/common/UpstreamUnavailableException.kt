package git.walhay.modweave.api.common

class UpstreamUnavailableException(val service: String, cause: Throwable? = null) :
    RuntimeException("$service service is temporarily unavailable", cause)
