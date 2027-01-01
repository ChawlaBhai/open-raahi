package app.raahi.core

/** The kind of bike, shown on its page in the garage. */
object Kind {
    const val ADV = "adv"; const val CRUISER = "cruiser"; const val SPORT = "sport"; const val NAKED = "naked"
    const val RETRO = "retro"; const val COMMUTER = "commuter"; const val SCOOTER = "scooter"
    val all = listOf(ADV to "Adventure", CRUISER to "Cruiser", SPORT to "Sport", NAKED to "Street", RETRO to "Classic", COMMUTER to "Commuter", SCOOTER to "Scooter")
    fun label(k: String) = all.firstOrNull { it.first == k }?.second ?: "Street"
}

class Make(val name: String, val short: String, val models: List<Pair<String, String>>)

/**
 * The bikes offered when a rider adds one: a make, its short name, then model to [Kind]. These are common in India.
 * Add a line here for a bike of your own; in the app, anything missing can be typed in by hand.
 */
object Catalog {
    private fun m(name: String, short: String, vararg models: Pair<String, String>) = Make(name, short, models.toList())
    val makes = listOf(
        m("Royal Enfield", "RE", "Himalayan 450" to Kind.ADV, "Himalayan 411" to Kind.ADV, "Scram 440" to Kind.ADV, "Guerrilla 450" to Kind.NAKED, "Classic 350" to Kind.RETRO, "Bullet 350" to Kind.RETRO,
            "Hunter 350" to Kind.NAKED, "Meteor 350" to Kind.CRUISER, "Goan Classic 350" to Kind.CRUISER, "Interceptor 650" to Kind.RETRO, "Continental GT 650" to Kind.SPORT, "Super Meteor 650" to Kind.CRUISER,
            "Shotgun 650" to Kind.CRUISER, "Bear 650" to Kind.RETRO, "Classic 650" to Kind.RETRO),
        m("KTM", "KTM", "390 Adventure" to Kind.ADV, "250 Adventure" to Kind.ADV, "390 Duke" to Kind.NAKED, "250 Duke" to Kind.NAKED, "200 Duke" to Kind.NAKED, "160 Duke" to Kind.NAKED, "RC 390" to Kind.SPORT, "RC 200" to Kind.SPORT, "890 Adventure R" to Kind.ADV),
        m("Bajaj", "BAJAJ", "Dominar 400" to Kind.NAKED, "Dominar 250" to Kind.NAKED, "Pulsar NS400Z" to Kind.NAKED, "Pulsar NS200" to Kind.NAKED, "Pulsar RS200" to Kind.SPORT, "Pulsar N250" to Kind.NAKED, "Pulsar N160" to Kind.NAKED,
            "Pulsar 220F" to Kind.SPORT, "Pulsar 150" to Kind.COMMUTER, "Avenger Cruise 220" to Kind.CRUISER, "Avenger Street 160" to Kind.CRUISER, "Freedom 125" to Kind.COMMUTER, "Platina" to Kind.COMMUTER, "Chetak" to Kind.SCOOTER),
        m("TVS", "TVS", "Apache RR 310" to Kind.SPORT, "Apache RTR 310" to Kind.NAKED, "Apache RTX 300" to Kind.ADV, "Apache RTR 200 4V" to Kind.NAKED, "Apache RTR 160 4V" to Kind.NAKED, "Ronin" to Kind.RETRO, "Raider 125" to Kind.COMMUTER,
            "NTorq 125" to Kind.SCOOTER, "Jupiter" to Kind.SCOOTER, "iQube" to Kind.SCOOTER),
        m("Hero", "HERO", "Xpulse 200 4V" to Kind.ADV, "Xpulse 210" to Kind.ADV, "Mavrick 440" to Kind.NAKED, "Karizma XMR" to Kind.SPORT, "Xtreme 250R" to Kind.NAKED, "Xtreme 160R" to Kind.NAKED, "Splendor Plus" to Kind.COMMUTER,
            "HF Deluxe" to Kind.COMMUTER, "Glamour" to Kind.COMMUTER, "Passion" to Kind.COMMUTER, "Xoom" to Kind.SCOOTER),
        m("Honda", "HONDA", "H'ness CB350" to Kind.RETRO, "CB350RS" to Kind.RETRO, "CB350" to Kind.RETRO, "CB300F" to Kind.NAKED, "CB300R" to Kind.NAKED, "NX500" to Kind.ADV, "NX200" to Kind.ADV, "Hornet 2.0" to Kind.NAKED,
            "Unicorn" to Kind.COMMUTER, "SP 125" to Kind.COMMUTER, "Shine" to Kind.COMMUTER, "Activa" to Kind.SCOOTER, "Dio" to Kind.SCOOTER, "XL750 Transalp" to Kind.ADV, "Africa Twin" to Kind.ADV, "Gold Wing" to Kind.CRUISER),
        m("Yamaha", "YAMAHA", "R15 V4" to Kind.SPORT, "MT-15" to Kind.NAKED, "R3" to Kind.SPORT, "MT-03" to Kind.NAKED, "FZ-S" to Kind.NAKED, "FZ-X" to Kind.RETRO, "XSR155" to Kind.RETRO, "Aerox 155" to Kind.SCOOTER, "RayZR" to Kind.SCOOTER, "Fascino" to Kind.SCOOTER),
        m("Suzuki", "SUZUKI", "V-Strom SX" to Kind.ADV, "V-Strom 800DE" to Kind.ADV, "Gixxer SF 250" to Kind.SPORT, "Gixxer 250" to Kind.NAKED, "Gixxer SF" to Kind.SPORT, "Gixxer" to Kind.NAKED, "Hayabusa" to Kind.SPORT,
            "Access 125" to Kind.SCOOTER, "Burgman Street" to Kind.SCOOTER, "Avenis" to Kind.SCOOTER),
        m("Triumph", "TRIUMPH", "Speed 400" to Kind.RETRO, "Speed T4" to Kind.RETRO, "Scrambler 400 X" to Kind.ADV, "Scrambler 400 XC" to Kind.ADV, "Thruxton 400" to Kind.SPORT, "Trident 660" to Kind.NAKED, "Tiger Sport 660" to Kind.ADV,
            "Street Triple" to Kind.NAKED, "Tiger 900" to Kind.ADV, "Bonneville T120" to Kind.RETRO, "Speed Twin" to Kind.RETRO),
        m("Harley-Davidson", "H-D", "X440" to Kind.RETRO, "Nightster" to Kind.CRUISER, "Sportster S" to Kind.CRUISER, "Fat Bob" to Kind.CRUISER, "Fat Boy" to Kind.CRUISER, "Street Glide" to Kind.CRUISER, "Pan America" to Kind.ADV),
        m("Jawa", "JAWA", "Jawa 42" to Kind.RETRO, "42 FJ" to Kind.RETRO, "42 Bobber" to Kind.CRUISER, "Perak" to Kind.CRUISER, "Jawa 350" to Kind.RETRO),
        m("Yezdi", "YEZDI", "Adventure" to Kind.ADV, "Scrambler" to Kind.RETRO, "Roadster" to Kind.CRUISER),
        m("BMW", "BMW", "G 310 GS" to Kind.ADV, "G 310 R" to Kind.NAKED, "G 310 RR" to Kind.SPORT, "F 900 GS" to Kind.ADV, "R 1300 GS" to Kind.ADV, "S 1000 RR" to Kind.SPORT, "R 18" to Kind.CRUISER),
        m("Kawasaki", "KAWASAKI", "Ninja 300" to Kind.SPORT, "Ninja 500" to Kind.SPORT, "Ninja 650" to Kind.SPORT, "Z650" to Kind.NAKED, "Z900" to Kind.NAKED, "Versys 650" to Kind.ADV, "Versys-X 300" to Kind.ADV, "KLX 230" to Kind.ADV,
            "W175" to Kind.RETRO, "Vulcan S" to Kind.CRUISER, "Ninja ZX-10R" to Kind.SPORT),
        m("Ducati", "DUCATI", "Scrambler" to Kind.RETRO, "Monster" to Kind.NAKED, "Multistrada V4" to Kind.ADV, "DesertX" to Kind.ADV, "Panigale V4" to Kind.SPORT, "Diavel V4" to Kind.CRUISER),
        m("Husqvarna", "HUSKY", "Svartpilen 401" to Kind.RETRO, "Svartpilen 250" to Kind.RETRO, "Vitpilen 250" to Kind.NAKED),
        m("Aprilia", "APRILIA", "RS 457" to Kind.SPORT, "Tuono 457" to Kind.NAKED, "Tuareg 660" to Kind.ADV, "SR 160" to Kind.SCOOTER),
        m("Benelli", "BENELLI", "TRK 502" to Kind.ADV, "TRK 251" to Kind.ADV, "Imperiale 400" to Kind.RETRO, "502C" to Kind.CRUISER),
        m("Ultraviolette", "UV", "F77" to Kind.SPORT, "X-47" to Kind.ADV),
        m("Ather", "ATHER", "450X" to Kind.SCOOTER, "450 Apex" to Kind.SCOOTER, "Rizta" to Kind.SCOOTER),
        m("Ola", "OLA", "S1 Pro" to Kind.SCOOTER, "Roadster" to Kind.NAKED),
    )
    fun kindOf(brand: String, model: String): String? = makes.firstOrNull { it.name == brand }?.models?.firstOrNull { it.first == model }?.second
}
