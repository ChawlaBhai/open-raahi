# Good first issues

Small and real. Each can be done without a bike, and most in an evening. Say in an issue that you are on it, so two people don't do the same one.

### 1. A short trip loses its decimals
A trip with one ride of 8.5 km shows "8 km". Distances on the trip page are cut to whole kilometres with `toInt()`. Show one decimal below 100 km, as `Fmt.km` in `core/RideService.kt` already does.
**Where:** `ui/Trips.kt`, the three places that use `rides.sumOf { it.km }` and `list.sumOf { it.km }`.

### 2. Tapping the search box doesn't bring the results back
Search for a place, tap MAP, then tap the search box again. Your words are still there, but the results only return once you type another letter. Opening the box should open the list.
**Where:** `ui/Where.kt`, the `typing` state and its `Field`.

### 3. Add your bike
The list has 21 makes, mostly those sold in India. Moto Guzzi, CFMoto, Vespa and Keeway are among the missing. One line for each make, with the kind of bike for each model. `CatalogTest` checks the list.
**Where:** `core/Bikes.kt`.

### 4. An emergency number for every country
The SOS sheet always offers 112. That works in India and the EU, but not everywhere. Let the rider change the number in their profile, with 112 as the start.
**Where:** `ui/Sos.kt`, the profile page in `ui/`, `core/Store.kt`.

### 5. Money that isn't rupees
Fuel cost in the garage is always shown with ₹. Read the currency sign from the phone's region, or let the rider pick one.
**Where:** `ui/Garage.kt`, `FuelTab`.
