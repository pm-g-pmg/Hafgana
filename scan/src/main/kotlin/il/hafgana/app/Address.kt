package il.hafgana.app

import kotlinx.serialization.Serializable

/** How precise an address is: the house, a street as a whole, or a town or quarter. */
enum class Precision { PLACE, STREET, HOUSE }

/** One suggestion of the address search, as the server hands it to phones. */
@Serializable
data class Address(val label: String, val lat: Double, val lon: Double, val precision: Precision = Precision.PLACE)

@Serializable
data class AddressList(val places: List<Address> = emptyList())
