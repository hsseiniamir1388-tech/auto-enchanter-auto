<!--suppress HtmlDeprecatedAttribute, CheckImageSize -->

<img alt="Auto Enchanter Cover" src="https://github.com/user-attachments/assets/2347c1cd-98a1-4a75-bd8e-410b5a37f0a7" />
<h3>Enchant items in the anvil automatically with minimal cost</h3>

> **Fork with the Auto set button.** Press Auto set in the anvil: it fetches armor and books from nearby shulker boxes, combines them, gets XP from a nearby lever and puts finished armor back into the boxes.
> - **Everything is found by content, not by colour.** Every box that is opened is remembered (which armor kinds, which recipe books and how many free slots it has), also across sessions in `config/auto-enchanter-boxes.txt`. Next time it goes straight to the box that holds the needed pieces or books; boxes with notes are trusted and not opened again just to check. Only boxes that were never looked into are checked once. The nearest lever in reach and the nearest anvil are used automatically; `/autoenchanter setlever` only pins a specific lever and `/autoenchanter shulkers` lists the boxes it sees.
> - **The uncolored box is the output box:** finished armor is put into the uncolored (plain) shulker box, even when it stands further away than the others; leftover books go back to a box that holds that book. Only when there is no uncolored box (or it is full) does it fall back to a box that already holds that kind of armor, then any box with room.
> - **Recipe in the config:** `config/auto-enchanter.json` (created on first start), format `"helmet": ["mending:1", "unbreaking:3", "protection:4"]` per armor kind. `"strictColors": true` switches the old colour rules back on (armor only from plain boxes, books by colour: yellow = Mending, white = Unbreaking, red = Protection, pink = Blast Protection); default is `false` = content only.
> - **Partly enchanted armor** that already has finished recipe steps is completed with the missing books; raw armor works as before. Anything unusual is left untouched in the box.
> - **Leftover books** are put back into a box that holds them before the next batch is fetched.
> - **Starts only when you say so:** nothing runs or clicks on its own after joining a world. Press Auto set in the anvil to begin; the saved station is only used once you press it.
> - **XP from Bottles o' Enchanting:** if there are Bottles o' Enchanting in the inventory, it closes the anvil and throws them right where it stands to get the levels (a stack from the bag is pulled into an empty hotbar slot first), so no walking to the lever is needed; the lever is only used when the bottles run out. If neither bottles nor a lever are left it says so.
> - **Safety on the lever:** a stop or a failed XP trip switches our lever off first; if the server does not confirm it off, it keeps checking and clicking (up to 20 times) instead of assuming one click was enough.
> - **Your input wins:** a fresh press of WASD, space, shift, E, Q, Esc or a mouse button in the game world stops the run at once (the mod's own walking never triggers this). Keys already held when Auto set starts (still holding W, or a key stuck after alt-tab) are ignored until released. Typing in chat is **not** a takeover; with a screen open only Esc stops it, so typing an anvil name or pressing E to close a window does not.
> - **Walking:** it tries the direct way first; as soon as a block is right in the way (a one-block step like a shulker box, or a wall) it hands over to a small A* search at once instead of pushing against it. The search plans a row of floor spots around walls, up single blocks (hops) and down ledges; on a hop it starts jumping early and keeps the jump held until it is on top. Like a person it cuts corners: when a later spot can be walked to in a straight line on the same level, the spots in between are skipped instead of turning at every block center. A spot is only used when it is within the real reach of the box or lever from there. If another player or mob stands right in the way, it waits about a second before pushing through.
> - **Retries:** a failed shulker or XP trip is tried up to two more times before stopping. A missing item, a missing anvil result, a lever that will not stay off, an unreachable box or a blocked walk never hangs silently: each has a short watchdog and stops with a clear reason (or skips that box and goes on). The standing spot and the anvil are remembered in `config/auto-enchanter-spot.txt`, so the next session finds the station again.
> - **Stop button:** press <kbd>End</kbd> or <kbd>Numpad 6</kbd> at any time, even with the anvil screen open; it closes the screen, turns the lever off if it was on, releases the movement keys and stops everything. `/autoenchanter cancel` and the Cancel button in the anvil do the same.

> [!WARNING]
> The mod is still not fully developed. You may experience instability, crashes or lags.
> Use at your own risk!
> Feel free to report any encountered issues or suggest improvements for the algorithm on [<kbd>GitHub</kbd>](https://github.com/gXLg/auto-enchanter)

<!--suppress HtmlDeprecatedAttribute-->
<div align="center">
  <hr>
  <img alt="Client-side badge" src="https://img.shields.io/endpoint?url=https%3A%2F%2Fgxlg.github.io%2Fbadges%2Fclientside.json" align="center">
  <a href="https://github.com/gXLg/MultiVersion"><img alt="MultiVersion badge" src="https://img.shields.io/endpoint?url=https%3A%2F%2Fgxlg.github.io%2Fbadges%2Fautoenchanter-multi.json" align="center"></a><br>
  <a href="https://modrinth.com/mod/auto-enchanter"><img alt="Modrinth badge" src="https://img.shields.io/badge/dynamic/json?labelColor=black&color=565&label=Modrinth&suffix=%20downloads&query=downloads&url=https://api.modrinth.com/v2/project/npOjHmZP&logo=data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAMAAABEpIrGAAAAIGNIUk0AAHomAACAhAAA+gAAAIDoAAB1MAAA6mAAADqYAAAXcJy6UTwAAAJPUExURQAAABvZahWnUha1WAYzGQlHIxvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZahvZav///9ScwmYAAADDdFJOUwAAAAAAAA8zW3uOYwIBK3rB6Pn+ml18KiGL5HEDquOIH07R/UzKz2zu+uLHIibtafWkVCMNBRqg7/RQuT8EQbvT+5ETDBSU/NAgCSdZlcQKii7mtxJY5fF/7D1SRkB+EcWh4UilOOtPMdTCR1PqN969vmGDCw7G4DSSsAcGHrSPr3bds5CEwDKoXumcZdwcG4KmjayX32A79pjOqRjIFoXynVYVgPi6qxDnL78p2obVJFquNbGZCPdyvHPZ1yhuh8s+iRzcsrEAAAABYktHRMQUDBvhAAAAB3RJTUUH5wQXDwgZWDUtiQAAAqRJREFUOMttU/k7lFEU/k4L4hsxtNAnhRgiJZOiSfbI2oJpmRFCi2kV0aaNVLTIEpVISmnf97r/WO+534yZnqfzw73vOe+559xz7rmKIoVYvLx95vj6qUSqVBW3sGrwnxsQaAwSwcDz5i9g0wxPfmFIqJCyiEgLE4vDl7iD8PGlETotIqOQahlAdJTLA5sWY5JsbNzysHiihEBWViRqRDOlgyFmJVtMq5JWJ5vhvyZlLevrEmUILKl8PihtvYWcYt6QLmNwFjjEb4SSkZnlZLO5yJzcPBg35bODwZfPZxYwWbC5sKjYzwBUkssxSg1wKNsCtHUb89vTy3GwopBxDmcJ9YdDJYB1B9t2WmUtcbtkqt18Mxsp9irsezS2VEu+uka/mqUWSrFd2VsnhLEetoZ9TFv3HwCexdUdjBWi0aH4YTuEvtoPM3/EO1nnuTpEjD2qHIM54DhR0wmA5hZySzIntyknsbZyi8IB0tp07tRpBDKfgeWsdDjHDlFGRIjnl3O0t573gcMFUBeVS1gvlxB1dOZxv0pIu9IF01UDZRdjr1SuZQhxvbvnRrmsMePmrdsrGPRaKP8OLtmn9KM7A4N3xb8yNExUb5RlZt2btpZbXajzPoYkBaDKrtADp3HkYdloo56ndgx37UcHxSP0tIWBGH9cg1nx6TJFTNhS7eCfcA1PJ+GgDbLDs2GuX3V05Ohj0xYSBGumyq/yfApw4EWTRxPJqxQvIF6+ks9Gr0d4nN+8Nbhoi+NdJEwVSc6hVNvHOUvg+5qeDxoP3GQz6x8/qXLuZ6Op7SPy+gNTnydSELabk1Z8Mbs/hlr4dbobfUgxJMS3UdXza9H33jqnA3/OH41FCZ7/l7HW8vOXiWc9GvPf06D953/T2O/EP8HBNtcH0Zm/lqFNUgTAex4AAAAldEVYdGRhdGU6Y3JlYXRlADIwMjMtMDQtMjNUMTU6MDg6MjQrMDA6MDAE5dOaAAAAJXRFWHRkYXRlOm1vZGlmeQAyMDIzLTA0LTIzVDE1OjA4OjI0KzAwOjAwdbhrJgAAACh0RVh0ZGF0ZTp0aW1lc3RhbXAAMjAyMy0wNC0yM1QxNTowODoyNSswMDowMITaQU0AAAAASUVORK5CYII=&style=flat-square" align="center"></a>
  <a href="https://github.com/gXLg/auto-enchanter/issues"><img alt="Issues" src="https://img.shields.io/github/issues-search?query=repo%3AgXLg%2Fauto-enchanter%20is%3Aissue%20state%3Aclosed&style=flat-square&logo=github&logoColor=fafbfc&label=Issues%20closed&labelColor=24292d&color=fafbfc" align="center"></a><br>
  <a href="https://discord.gg/aYBrWe5Jtt"><img alt="Discord" src="https://img.shields.io/discord/1401376830916788306?style=flat-square&logo=discord&logoColor=black&label=gXLg%20Lounge&labelColor=orange&color=black" align="center"></a>
  <a href="https://www.paypal.com/donate?hosted_button_id=DVC2UQP2AXR68"><img alt="PayPal" src="https://img.shields.io/endpoint?url=https%3A%2F%2FgXLg.github.io%2Fbadges%2Fdonate.json" align="center"></a>
  <hr>
</div>

<h1 align="center">
    <img src="https://github.com/user-attachments/assets/ba75f125-a47f-4b4b-a667-77f183285895" alt="Enchanted Book" align="center">
    Usage<img src="https://github.com/user-attachments/assets/ba75f125-a47f-4b4b-a667-77f183285895" alt="Enchanted Book" align="center">
</h1>

1. Open an anvil
2. Click on the <kbd>Select</kbd> button; to cancel selection, press <kbd>Cancel</kbd>
3. First select the target item (will be highlighted blue)
4. Then select all the sacrifices you want to make (highlighted green)
5. Once you selected everything, press the <kbd>Calculate</kbd> button
6. Auto Enchanter will check for any incompatible enchantments and start to iterate all possibilities to apply the
   enchantments
    * Even if you close the anvil screen, the calculation will continue
    * To stop, either press <kbd>Cancel</kbd> inside the anvil screen or use the client-side
      command `/autoenchanter cancel`
    * Note, that the calculation uses a lot of resources and the speed depends on your hardware
    * Even with a decent setup, only up to 14 items can be calculated in under 5 minutes
7. When the calculation process is finished, Auto Enchanter will notify you
    * If you are in the anvil screen, you will see the message written there
    * Else, you will get a text message in the chat
8. After opening the anvil again, you can choose between <kbd>Start enchanting</kbd> and <kbd>Cancel</kbd>
9. Automatic enchanting works by simulating slot clicks, and most servers should allow this
    * If your anvil breaks while enchanting, or you close the anvil screen yourself,
      you can simply re-open an anvil and press <kbd>Start enchanting</kbd> again
    * It will continue from where it left off
    * Before each combination, Auto Enchanter will check if you have enough levels, meaning you don't have to have
      all the levels before enchanting and can gradually receive them in between combinations
    * Even if you canceled in middle of the enchanting process,
      re-selecting all the used and unused books should be able to find a way to obtain the wished result for the same
      price as before

<table align="left">
    <tr><td><img src="https://github.com/user-attachments/assets/16c659bd-b58c-4668-97d7-75d5060c6043" alt="Selection" height="200" width="368"></td></tr>
    <tr><td><b>Selecting items for enchanting</b></td></tr>
</table>
<table>
    <tr><td><img src="https://github.com/user-attachments/assets/59f3a0de-b7ca-4d89-bae5-fa5fab4142b9" alt="Ready" height="200" width="368"></td></tr>
    <tr><td><b>Success message</b></td></tr>
</table>
<br clear="left">
<table align="left">
    <tr><td><img src="https://github.com/user-attachments/assets/5bdd73db-4042-4de7-917f-b9cc65d9e2e1" alt="Calculation" height="200" width="368"></td></tr>
    <tr><td><b>Calculation process with visualization</b></td></tr>
</table>
<table>
    <tr><td><img src="https://github.com/user-attachments/assets/77bfbe19-fe19-4e28-8403-79b618e180cc" alt="Enchanting" height="200" width="368"></td></tr>
    <tr><td><b>Automatic enchanting</b></td></tr>
</table>

---

<h1 align="center">
    <img src="https://github.com/user-attachments/assets/ba75f125-a47f-4b4b-a667-77f183285895" alt="Enchanted Book" align="center">
    Enchantment Combinations<img src="https://github.com/user-attachments/assets/ba75f125-a47f-4b4b-a667-77f183285895" alt="Enchanted Book" align="center">
</h1>

If your selected items contain **incompatible enchantments**, the mod decides which to keep based on the list of
enchantments on the target item. For every pair of enchantments, that is incompatible, the enchantment which is also
applied to the target item, will be kept, while the other one will be ignored. If not all conflicts could have been
resolved, the calculation process is not started and an error will appear.

Sometimes you can't just enchant using max-level books. Either you don't yet have the required books,
you are enchanting with Wind Burst, or you are playing with the Villager Trades Re-Balance.
Auto Enchanter takes care of such scenarios, and considers the **book levels** when calculating all the orders,
to ensure that the **highest achievable level** is reached.

Auto Enchanter also supports books and items with **multiple enchantments**, adjusting its calculation algorithm
to consider only valid combinations. This process is a little fragile and is still being tested. When there are
wasted or inefficiently used books, Auto Enchanter should throw an error before calculating in most cases. However,
sometimes if the combination of the books is more complex, Auto Enchanter will begin calculating and won't find any
fitting enchantment trees.

---

<h1 align="center">
    <img src="https://github.com/user-attachments/assets/ba75f125-a47f-4b4b-a667-77f183285895" alt="Enchanted Book" align="center">
    Error Messages<img src="https://github.com/user-attachments/assets/ba75f125-a47f-4b4b-a667-77f183285895" alt="Enchanted Book" align="center">
</h1>

> Some items are incompatible or useless

Incompatible enchantments were found and some books contain no useful enchantments

> Enchantment &lt;...&gt; has wasted items

This enchantment has books and items of different levels, and they don't add up to the max level

> Some items' every enchantment is ignored

After adding all incompatible enchantments into the ignore list, some items have no useful enchantments anymore

> Some items' every enchantment is wasted

After creating the merge tree of the different levels of an enchantment,
some items' every enchantment will be wasted in the enchanting process

> Couldn't find a tree

Since not all edge cases can be eliminated before the calculation,
there are additional checks inside the algorithm to discard invalid enchanting orders;
if all such orders were invalid, this error message appears

---

TODO:

* check de-sync when "no trees" happens too quickly
* add config
* config: disregard wasted books
* config: >40 xp custom enchantments
* add progress command and time estimation

---

<h2 align="center">
    <img src="https://github.com/user-attachments/assets/ba75f125-a47f-4b4b-a667-77f183285895" alt="Enchanted Book" align="center" height="42">
    About Me<img src="https://github.com/user-attachments/assets/ba75f125-a47f-4b4b-a667-77f183285895" alt="Enchanted Book" align="center" height="42">
</h2>

I am a computer science student in Germany and have a part-time job at a tech company.
Apart from that, I enjoy my free time by spending it with friends, chatting online or gaming.

If you want to keep this project alive, found it helpful or just want to support and motivate me to go on,
you could consider making a small [<kbd>☕ donation</kbd>](https://www.paypal.com/donate?hosted_button_id=DVC2UQP2AXR68).
