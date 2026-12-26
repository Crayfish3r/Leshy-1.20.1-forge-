# LESHY 0.4.1 — Flashier integration

Патч поверх LESHY 0.4.0 Resistance. Распаковать в корень проекта с заменой файлов, затем `./gradlew.bat clean build` (JDK 17, Forge 47.4.20). Ожидаемый JAR: `build/libs/leshy-0.4.1.jar`. Заменить LESHY на сервере и клиентах, старый JAR удалить. Сетевой протокол не менялся. Flashier Atmosphere 0.2.0-alpha и оригинальный Flashier Flashlights 1.2.0 пересобирать не нужно. Они не входят в патч; дополнительной compile-зависимости нет.

## Источник состояния

Проверено по переданному `flashier-atmosphere-source.zip`: исходники `ItemProfile`, `ProfileRegistry`, `BeamProfile`, `ModItems` и байткод оригинального JAR (`FlashlightToggleHandler`, `FlashlightItem`, `BatteryItem`, `FlashlightConfig`, `FlashlightEnergyHandler`). Адаптер связывает их публичные методы по точным сигнатурам. Отсутствие модов или несовместимый API не останавливают LESHY; луч не учитывается и ошибка отражается в диагностике. Оригинальные моды не изменены.

- `ItemProfile.held(Player)` выбирает фонарь в руках (основная рука приоритетна); должны совпасть активная рука из `FlashlightToggleHandler.getFlashlightHand(UUID)` и выбранный предмет. При несогласованности требуется штатное переключение фонарика.
- `FlashlightToggleHandler.isFlashlightOn(UUID)` и `FlashlightItem.isFlashlightOn(ItemStack)` должны подтвердить включение. Одного наличия предмета недостаточно.
- `FlashlightConfig.REQUIRE_BATTERY_TO_FUNCTION` определяет необходимость батареи. При включённом требовании `FlashlightItem.getBatteryInSlot(ItemStack)` и `BatteryItem.getEnergyStored(ItemStack)` проверяют реальную батарейку и положительный остаток FE. Нулевой заряд отключает вклад сразу при следующем семпле сопротивления. При штатном режиме без батареи заряд не требуется. LESHY не расходует FE и не меняет NBT.
- `ProfileRegistry.server(ItemProfile.type(stack))` отдаёт текущие дальность, полуугол и brightnessMultiplier всех шести фонариков. После `/flashlight reload` следующий семпл использует новый валидный серверный профиль; повторная загрузка LESHY не требуется. Никакого дублирования JSON/кэша профилей.
- Геометрия сопротивления остаётся из 0.4.0: луч от глаз игрока в направлении взгляда, дистанция, полуугол, спад яркости, raycast на препятствия; проверка раз в 5 тиков. Это серверное приближение, не пиксельная копия шейдера (не учитывает клиентское мерцание, цвет, hotspot, spill, точное положение фонаря в анимации). Действие только на физического Лешего и для допустимых Utopia участников. Баланс Resistance не менялся.

## Настройки и диагностика

В `leshy-server.toml` секция `[flashierBridge]` содержит `enabled = true` (по умолчанию). Прежние `activeTagPath`, `energyTagPath`, `requirePositiveEnergy` больше не используются; Forge может удалить устаревшие ключи при коррекции конфига. Отключение bridge не выключает фонарики в оригинальном моде. Доверенный серверный `ServerBeamApi.register` остаётся доступен и имеет приоритет; null от provider не вызывает fallback.

`/leshy resistance` — статус; `/leshy resistance light <игрок>` — ID, причина отказа/активная рука, заряд и параметры эффективного луча. `/leshy resistance reload` — повторное связывание API, не перезагрузка оптики. Оптика меняется через штатный `/flashlight reload`.

## Статус

Сигнатуры сверены с исходниками и `javap` оригинального и собранного addon JAR. Сборка с ForgeGradle и запуск в Minecraft здесь не выполнены: локального кэша Forge/Gradle и JDK 17 toolchain нет. Совместимость с конкретной серверной сборкой и модами рендера не подтверждена. Исходный JAR фонариков не распространяется.
