# Right-clicking a fence or a knot
"Player leads mobs" means one or more mobs are on a lead held by the player.

- Empty hands (both)
    - Player leads no mobs
        - Fence has no knot
            - Interact with fence: Nothing happens
            - Modifier interact with fence: Nothing happens
        - Fence has knot attached to mobs
            - Interact with fence: Nothing happens
            - Modifier interact with fence: Nothing happens
            - Interact with knot: Player picks up all attached leads
            - Modifier interact with knot: Nothing happens
        - Fence has knot attached to another fence
            - Not possible in Vanilla
    - Player leads mobs
        - Fence has no knot
            - Interact with fence: All leads are tied to the fence, creating new knot
            - Modifier interact with fence: All leads are tied to the fence, creating new knot
        - Fence has knot attached to player
            - Not possible in Vanilla
        - Fence has knot attached to mobs
            - Interact with fence: All mobs player leads are moved to the existing knot
            - Modifier interact with fence: All mobs player leads are moved to the existing knot
            - Interact with knot: All mobs player leads are moved to the existing knot (the knot's own mobs stay on it)
            - Modifier interact with knot: All mobs player leads are moved to the existing knot
        - Fence has knot attached to another fence
            - Not possible in Vanilla
- Lead in main hand or off-hand
    - Same as empty hands in every case: the lead item is never consumed and never checked
    - A modifier interact with the fence still ties the mobs, because it goes through the lead item (`LeadItem.useOn`) instead of the fence
- Other item in main hand or off-hand (and no lead in the other hand)
    - Player leads no mobs
        - Same as empty hands
    - Player leads mobs
        - Fence, with or without knot
            - Interact with fence: Same as empty hands
            - Modifier interact with fence: Mobs are NOT tied. Sneaking with an item in either hand skips the fence's own interaction, and the item is used instead (e.g. a block is placed against the fence)
        - Knot
            - Same as empty hands (a knot is an entity, sneaking does not skip its interaction)
- Shears in the clicked hand
    - Interact or modifier interact with knot: All leads on the knot are cut and dropped as items, the knot is removed, the shears take damage. This is checked before anything else
    - Fence: Same as "Other item"

# Limits
- A mob is only moved to a knot or to the player if it is within its lead's snap distance of the new holder. Mobs that are too far stay where they are
- If none of the player's mobs can be tied, a knot that was created for that click is removed again and nothing happens
- A click on a fence looks for the player's mobs in a 32 block cube around the fence. A click on a knot looks in a 32 block cube around the player
- One click on a knot never does both: if the player leads mobs, they are moved to the knot and the knot's mobs are not picked up

# Other ways a knot is removed
- Punching (left-click) the knot: the knot is removed, its mobs are released and their leads drop
- The last mob leaves the knot (picked up, lead broken, mob died): the knot is removed
- The fence is broken: the knot notices at its next check (every 100 ticks), so it can float for up to 5 seconds
- Knots are not saved with the world. They are created again from the lead data of the mobs when those load
