package uk.co.sallery.triptyque.meural

/**
 * Endpoints for the Meural cloud and the NETGEAR account sign-in it now depends on.
 * API reference: https://documenter.getpostman.com/view/1657302/RVnWjKUL (2017; authentication there is obsolete).
 * The NETGEAR flow follows https://github.com/GuySie/ha-meural (custom_components/meural/netgear_auth.py).
 */
data class MeuralConfig(
    val baseUrl: String = "https://api.meural.com/v1",
    val cognitoUrl: String = "https://cognito-idp.eu-west-1.amazonaws.com/",
    val accountsUrl: String = "https://accounts2.netgear.com",
    val cognitoClientId: String = "487bd4kvb1fnop6mbgk8gu5ibf",
    val oauthClientId: String = "3ui6nklcaqoij8inrkm06gfk4s",
)
