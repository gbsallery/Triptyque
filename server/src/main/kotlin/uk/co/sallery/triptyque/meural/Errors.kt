package uk.co.sallery.triptyque.meural

/** NETGEAR or Meural rejected the credentials, verification code or token. The user must sign in (again). */
class MeuralAuthException(message: String) : Exception(message)

/** NETGEAR's firewall (AWS WAF) blocked the request from this network. */
class MeuralBlockedException(message: String) : Exception(message)

/** Any other unexpected NETGEAR or Meural response. */
class MeuralException(message: String) : Exception(message)
