import yaml
B="§x§0§0§d§2§f§9"; G="§7"; W="§f"; D="§8"; E="§c"; OK="§a"
P=f"{D}[{B}Приват{D}] {G}"
def h(cmd,desc): return f"{B}▍ {W}{cmd} {D}— {G}{desc}"
def head(t): return f"{D}§m          §r {B}§l{t} {D}§m          "
def err(t): return P+E+t
m={}
m.update({
"cooldown":P+f"Подождите {B}%time% сек.{G} перед установкой следующего привата.",
"no_such_command":P+f"Такой команды нет. Список команд: {B}/ps help",
"no_access":err("Здесь это запрещено."),
"no_room_in_inventory":err("В инвентаре нет места."),
"no_room_dropping_on_floor":P+"В инвентаре нет места, предмет выпал на землю.",
"invalid_block":err("Это не блок привата."),
"not_enough_money":err(f"Недостаточно денег. Нужно: {B}%price%"),
"paid_money":P+f"Вы заплатили {B}%price%{G} монет.",
"invalid_world":err("Неверный мир."),
"must_be_player":err("Эту команду может использовать только игрок."),
"go_back_page":G+"Предыдущая страница",
"go_next_page":G+"Следующая страница",
"page_does_not_exist":err("Такой страницы нет."),
"help":head("ПРИВАТЫ")+"\n"+h("/ps help","список команд"),
"help_next":f"{G}Следующая страница: {B}/ps help %page%",
"command_requires_player_name":err("Укажите ник игрока."),
})
np={"toggle":"включать и выключать установку приватов","create":"ставить приваты","create_specific":"ставить этот тип привата",
"destroy":"ломать блок привата","members":"управлять участниками","owners":"управлять владельцами","admin":"использовать эту команду",
"count":"использовать эту команду","count_others":"смотреть чужие приваты","flags":"менять флаги","per_flag":"менять этот флаг",
"rent":"сдавать приваты в аренду","tax":"платить налоги","buysell":"покупать и продавать приваты","unhide":"показывать блок привата",
"hide":"скрывать блок привата","info":"смотреть информацию о привате","priority":"менять приоритет","region":"использовать команды регионов",
"tp":"телепортироваться к чужим приватам","home":"телепортироваться к своим приватам","unclaim":"снимать приват","unclaim_remote":"снимать приват удалённо",
"view":"смотреть границы привата","give":"выдавать блоки привата","get":"получать блоки привата","sethome":"ставить точку дома привата",
"list":"смотреть список приватов","list_others":"смотреть чужие приваты","name":"называть приваты","setparent":"назначать родительский регион",
"setparent_others":"наследовать от чужого региона","merge":"объединять приваты"}
for k,v in np.items(): m["no_permission_"+k]=err(f"У вас нет прав {v}.")
m["psregion"]={
"added_to_region":P+f"{B}%player%{G} добавлен в приват.",
"added_to_region_specific":P+f"{B}%player%{G} добавлен в приват {B}%region%{G}.",
"removed_from_region":P+f"{B}%player%{G} удалён из привата.",
"removed_from_region_specific":P+f"{B}%player%{G} удалён из привата {B}%region%{G}.",
"not_in_region":err("Вы не стоите в привате."),
"player_not_found":err("Игрок не найден."),
"not_ps_region":err("Это не приват."),
"region_does_not_exist":err("Такого привата нет."),
"no_regions_owned":err("У вас нет приватов в этом мире."),
"no_region_permission":err("У вас нет прав делать это в этом привате."),
"protected":P+f"{OK}Территория защищена! {G}Управление приватом: {B}/ps help",
"no_longer_protected":P+"Территория больше не защищена.",
"cant_protect_that":err("Эту территорию нельзя защитить."),
"reached_region_limit":err(f"Больше приватов поставить нельзя. Лимит: {B}%limit%"),
"reached_per_block_region_limit":err(f"Больше приватов этого типа поставить нельзя. Лимит: {B}%limit%"),
"world_denied_create":err("В этом мире нельзя ставить приваты."),
"region_overlap":err("Здесь нельзя поставить приват: он заходит на чужую территорию."),
"region_too_close":err(f"Приват должен быть минимум в {B}%num%{E} блоках от чужих приватов."),
"cant_teleport":err("Телепорт заблокирован чужим приватом."),
"specify_id_instead_of_alias":P+f"Найдено несколько приватов с таким названием, укажите ID.\n{G}Приваты: {B}%regions%",
"region_not_adjacent":err("Слишком много отдельных приватов. Поставьте блок ближе к своим приватам."),
"not_overlapping":err("Эти приваты не пересекаются."),
"multi_region_does_not_exist":err("Одного из этих приватов не существует."),
"no_region_holes":err("Внутри привата получилась незащищённая дыра, так нельзя."),
"delete_region_prevented":P+"Приват нельзя удалить: в объединённом привате появится дыра.",
"not_owner":err("Вы не владелец этого привата."),
"cannot_merge_rented_region":err(f"Нельзя объединить: приват {B}%region%{E} сдаётся в аренду."),
"no_permission_region_type":err("У вас нет прав на этот тип привата."),
"hidden":P+"Блок привата скрыт.",
"must_be_placed_in_existing_region":err("Это можно поставить только внутри своего привата."),
"already_in_location_is_hidden":err("Здесь уже есть приват (возможно, его блок скрыт)."),
"cannot_remove_yourself_last_owner":err("Нельзя удалить себя: вы последний владелец."),
"cannot_remove_yourself_all_regions":err("Нельзя удалить себя сразу из всех приватов."),
}
m["toggle"]={"help":h("/ps on | off","вкл/выкл установку приватов"),"help_desc":"Включает или выключает установку приватов блоками.",
"toggle_on":P+f"Установка приватов {OK}включена{G}.","toggle_off":P+f"Установка приватов {E}выключена{G}."}
m["count"]={"count_help":h("/ps count [ник]","сколько у вас приватов"),"count_help_desc":"Показывает, сколько приватов у вас или у другого игрока.",
"personal_region_count":P+f"Ваших приватов в этом мире: {B}%num%","personal_region_count_merged":f"{G}С учётом объединённых: {B}%num%",
"other_region_count":P+f"Приватов игрока {B}%player%{G} в этом мире: {B}%num%","other_region_count_merged":f"{G}С учётом объединённых: {B}%num%"}
m["flag"]={"help":h("/ps flag","флаги привата"),"help_desc":"Меняет настройки (флаги) привата, в котором вы стоите.",
"flag_set":P+f"Флаг {B}%flag%{G} изменён.","flag_not_set":err(f"Флаг {B}%flag%{E} не изменён. Проверьте значение."),
"flag_prevent_exploit":err("Отключено для защиты от багов."),"flag_prevent_exploit_hover":E+"Отключено для безопасности",
"gui_header":head("ФЛАГИ")+f"\n{G}Нажмите на флаг, чтобы изменить","gui_hover_set":B+"Нажмите, чтобы установить",
"gui_hover_set_text":f"{B}Нажмите, чтобы изменить\n{G}Сейчас: {W}%value%","hover_change_group":f"{G}Нажмите, чтобы флаг действовал только на: {B}%group%",
"hover_change_group_null":E+"Сначала задайте значение флага."}
m["rent"]={"help":h("/ps rent","аренда привата"),"help_desc":"Сдать приват в аренду или снять чужой.","help_header":head("АРЕНДА"),
"already_renting":err("Приват уже сдаётся в аренду. Сначала остановите аренду."),"not_rented":err("Этот приват не арендуется."),
"lease_success":P+f"Условия аренды:\n{G}Цена: {B}%price%\n{G}Период оплаты: {B}%period%","stopped":P+"Аренда остановлена.",
"evicted":P+f"Арендатор {B}%tenant%{G} выселен.","not_renting":err("Этот приват не сдаётся в аренду."),
"paid_landlord":P+f"{B}%tenant%{G} заплатил {B}%price%{G} за аренду {B}%region%{G}.","paid_tenant":P+f"Вы заплатили {B}%price%{G} игроку {B}%landlord%{G} за {B}%region%{G}.",
"renting_landlord":P+f"{B}%player%{G} теперь арендует {B}%region%{G}.","renting_tenant":P+f"Вы арендуете {B}%region%{G} за {B}%price%{G} каждые {B}%period%{G}.",
"not_tenant":err("Вы не арендатор этого привата."),"tenant_stopped_landlord":P+f"{B}%player%{G} больше не арендует {B}%region%{G}. Приват снова свободен.",
"tenant_stopped_tenant":P+f"Вы больше не арендуете {B}%region%{G}.","being_sold":err(f"Приват продаётся. Сначала введите {B}/ps sell stop"),
"evict_no_money_tenant":P+f"Вас {E}выселили{G} из {B}%region%{G}: не хватило денег на аренду ({B}%price%{G}).",
"evict_no_money_landlord":P+f"{B}%tenant%{G} {E}выселен{G} из {B}%region%{G}: не смог оплатить аренду.",
"cannot_rent_own_region":err("Нельзя арендовать свой приват."),"reached_limit":err("Вы арендуете максимум приватов."),
"price_too_low":err(f"Слишком низкая цена (больше {B}%price%{E})."),"price_too_high":err(f"Слишком высокая цена (меньше {B}%price%{E})."),
"period_too_short":err(f"Слишком короткий период (больше {B}%period%{E} сек.)."),"period_too_long":err(f"Слишком длинный период (меньше {B}%period%{E} сек.)."),
"period_invalid":err(f"Неверный период. Пример: {B}24h{E} — раз в день."),"cannot_break_while_renting":err("Нельзя сломать приват, пока он сдан в аренду.")}
m["tax"]={"help":h("/ps tax","налоги привата"),"help_desc":"Посмотреть и оплатить налоги приватов.","help_header":head("НАЛОГИ"),
"disabled_region":err("Для этого привата налоги отключены."),"set_as_autopayer":P+f"Налоги за {B}%region%{G} теперь платятся автоматически с вашего счёта.",
"set_no_autopayer":P+f"Налоги за {B}%region%{G} теперь нужно платить вручную.","paid":P+f"Оплачено {B}%amount%{G} налога за {B}%region%{G}.",
"info_header":head("НАЛОГИ")+f"\n{G}Нажмите на приват для подробностей","join_msg_pending_payments":P+f"За ваши приваты нужно заплатить {B}%money%{G} налога.\n{G}Подробнее: {B}/ps tax info",
"player_region_info":f"{B}▍ {W}%region% {D}— {G}долг {B}%money%","player_region_info_autopayer":f"{B}▍ {W}%region% {D}— {G}долг {B}%money% {D}(автооплата)",
"click_to_show_more_info":G+"Нажмите, чтобы узнать больше","region_info_header":head("%region%"),
"region_info":f"{B}▍ {G}Налог: {W}%taxrate%\n{B}▍ {G}Период: {W}%taxperiod%\n{B}▍ {G}Срок оплаты: {W}%taxpaymentperiod%\n{B}▍ {G}Автооплата: {W}%taxautopayer%\n{B}▍ {G}Долг: {W}%taxowed%",
"next_page":f"{G}Следующая страница: {B}/ps tax info -p %page%"}
m["buy"]={"help":h("/ps buy","купить приват, в котором стоите"),"help_desc":"Покупает приват, в котором вы стоите, если он продаётся.",
"not_for_sale":err("Этот приват не продаётся."),"stop_sell":P+"Приват снят с продажи.",
"sold_buyer":P+f"Вы купили {B}%region%{G} за {B}%price%{G} у {B}%player%{G}.","sold_seller":P+f"Вы продали {B}%region%{G} за {B}%price%{G} игроку {B}%player%{G}."}
m["sell"]={"help":h("/ps sell <цена | stop>","продать приват"),"help_desc":"Выставляет на продажу приват, в котором вы стоите.",
"rented_out":err("Приват сдан в аренду. Сначала остановите аренду."),"for_sale":P+f"Приват выставлен на продажу за {B}%price%{G}."}
m["visibility"]={"hide_help":h("/ps hide","скрыть блок привата"),"hide_help_desc":"Прячет блок привата, приват продолжает работать.",
"unhide_help":h("/ps unhide","показать блок привата"),"unhide_help_desc":"Возвращает скрытый блок привата на место.",
"already_not_hidden":P+"Блок привата и так не скрыт.","already_hidden":P+"Блок привата уже скрыт."}
m["info"]={"help":h("/ps info","информация о привате"),"help_desc":"Встаньте в приват и узнайте, чей он, кто в нём и какие флаги.",
"header":head("ПРИВАТ"),"type2":f"{B}▍ {G}Тип: {W}%type%","may_be_merged":G+"(может быть объединён с другими)","merged2":f"{B}▍ {G}Объединён с: {W}%merged%",
"members2":f"{B}▍ {G}Участники: {W}%members%","no_members":G+"нет","owners2":f"{B}▍ {G}Владельцы: {W}%owners%","no_owners":G+"нет",
"flags2":f"{B}▍ {G}Флаги: {W}%flags%","no_flags":G+"нет","region2":f"{B}▍ {G}Приват: {W}%region%","priority2":f"{B}▍ {G}Приоритет: {W}%priority%",
"parent2":f"{B}▍ {G}Родитель: {W}%parentregion%","bounds_xyz":f"{B}▍ {G}Границы: {W}(%minx%, %miny%, %minz%) → (%maxx%, %maxy%, %maxz%)",
"bounds_xz":f"{B}▍ {G}Границы: {W}(%minx%, %minz%) → (%maxx%, %maxz%)","seller2":f"{B}▍ {G}Продавец: {W}%seller%","price2":f"{B}▍ {G}Цена: {W}%price%",
"tenant2":f"{B}▍ {G}Арендатор: {W}%tenant%","landlord2":f"{B}▍ {G}Арендодатель: {W}%landlord%","rent2":f"{B}▍ {G}Аренда: {W}%rent%",
"available_for_sale":P+f"{OK}Этот приват продаётся!","available_for_rent":P+f"{OK}Этот приват сдаётся в аренду!"}
m["priority"]={"help":h("/ps priority [число]","приоритет привата"),"help_desc":"Задаёт приоритет привата, когда приваты пересекаются.",
"info":P+f"Приоритет: {B}%priority%","set":P+"Приоритет изменён.","error":err("Не удалось прочитать число, проверьте ввод.")}
m["region"]={"help":h("/ps region <list | remove | disown> <ник>","приваты игрока"),"help_desc":"Посмотреть или изменить приваты другого игрока.",
"not_found_for_player":P+f"У игрока {B}%player%{G} нет приватов в этом мире.","list":P+f"Приваты игрока {B}%player%{G}: {B}%regions%",
"remove":P+f"Все приваты игрока {B}%player%{G} в этом мире удалены.","disown":P+f"{B}%player%{G} больше не владеет приватами в этом мире.",
"error_search":err(f"Не удалось найти приваты {B}%player%{E}. Проверьте ник.")}
m["tp"]={"help":h("/ps tp <ник> [номер]","телепорт к привату игрока"),"help_desc":"Телепортирует к привату другого игрока.",
"number_above_zero":err("Введите число больше 0."),"valid_number":err("Введите правильное число."),
"only_has_regions":err(f"У {B}%player%{E} всего {B}%num%{E} приватов в этом мире."),"tping":P+"Телепортируем...",
"error_name":err("Ошибка телепорта к привату."),"error_tp":err("Не удалось найти приват для телепорта."),
"in_seconds":P+f"Телепорт через {B}%seconds%{G} сек. Не двигайтесь!","cancelled_moved":err("Телепорт отменён: вы сдвинулись.")}
m["home"]={"help":h("/ps home [название]","телепорт к своему привату"),"help_desc":"Телепортирует к одному из ваших приватов.",
"header":head("МОИ ПРИВАТЫ")+f"\n{G}Нажмите на приват, чтобы телепортироваться","click_to_tp":B+"Нажмите, чтобы телепортироваться",
"next_page":f"{G}Следующая страница: {B}/ps home -p %page%"}
m["unclaim"]={"help":h("/ps unclaim","снять приват и забрать блок"),"help_desc":"Удаляет приват, в котором вы стоите, и возвращает блок в инвентарь.",
"header":head("СНЯТЬ ПРИВАТ")+f"\n{G}Нажмите на приват, чтобы снять его"}
m["view"]={"help":h("/ps view","показать границы привата"),"help_desc":"Подсвечивает границы привата на 30 секунд.",
"cooldown":err(f"Подождите немного перед повторным {B}/ps view"),"generating":P+"Показываем границы...",
"generate_done":P+f"{OK}Готово! {G}Границы исчезнут через 30 секунд.","removing":P+f"Убираем границы...\n{G}Если остались призрачные блоки, перезайдите."}
m["admin"]={"help":h("/ps admin","админ-команды"),"help_desc":f"Подробнее: /ps admin help",
"cleanup_header":f"{B}Очистка %arg% — %days% дн.\n{D}§m                    ","cleanup_footer":f"{D}§m                    \n{B}Очистка %arg% завершена.",
"hide_toggled":P+f"Все блоки приватов в этом мире: {B}%message%","last_logon":P+f"{B}%player%{G} заходил {B}%days%{G} дн. назад.",
"is_banned":P+f"{B}%player%{G} забанен.","error_parsing":err("Неверное число дней."),"console_world":err("Укажите мир последним параметром."),
"lastlogons_header":f"{B}Не заходили %days%+ дней:\n{D}§m                    ","lastlogons_line":f"{B}▍ {W}%player% {D}— {G}%time% дн.",
"lastlogons_footer":f"{D}§m                    \n{G}Показано: {B}%count%\n{G}Проверено: {B}%checked%"}
m["reload"]={"help":h("/ps reload","перезагрузить конфиг"),"help_desc":"Перезагружает настройки плагина.","start":P+"Перезагружаем конфиг...","complete":P+f"{OK}Конфиг перезагружен."}
m["addremove"]={"help":h("/ps add | remove <ник>","добавить/удалить друга"),"help_desc":"Друг сможет строить и открывать сундуки в вашем привате.",
"owner_help":h("/ps addowner | removeowner <ник>","добавить/удалить совладельца"),"owner_help_desc":"Совладелец может всё то же, что и вы, включая управление приватом.",
"player_reached_limit":err("У этого игрока уже максимум приватов."),"player_needs_to_be_online":err("Игрок должен быть в сети.")}
m["get"]={"help":h("/ps get [блок]","получить блок привата"),"help_desc":"Получить или купить блок привата.","gotten":P+f"{OK}Блок привата добавлен в инвентарь.",
"no_permission_block":err("У вас нет прав на этот блок."),"header":head("БЛОКИ ПРИВАТА")+f"\n{G}Нажмите на блок, чтобы получить",
"gui_block":f"{B}▍ {W}%alias% {D}— {G}%description% {D}({W}%price%{D})","gui_hover":B+"Нажмите, чтобы получить %alias%"}
m["give"]={"help":h("/ps give <блок> <ник> [кол-во]","выдать блок привата"),"help_desc":"Выдаёт игроку блок привата.",
"given":P+f"Выдано: {B}%block%{G} игроку {B}%player%{G}.","no_inventory_room":err("У игрока нет места в инвентаре.")}
m["sethome"]={"help":h("/ps sethome","точка дома привата"),"help_desc":"Ставит точку телепорта привата туда, где вы стоите.","set":P+f"Точка дома для {B}%psid%{G} поставлена здесь."}
m["list"]={"help":h("/ps list [ник]","список приватов"),"help_desc":"Показывает ваши приваты или приваты другого игрока.","header":head("ПРИВАТЫ %player%"),
"owner":f"{B}▍ {G}Владелец:","member":f"{B}▍ {G}Участник:","no_regions":P+"У вас пока нет приватов.","no_regions_player":P+f"У {B}%player%{G} нет приватов."}
m["name"]={"help":h("/ps name <название | none>","назвать приват"),"help_desc":"Даёт приватy название, чтобы его было легче найти.",
"removed":P+f"Название привата {B}%id%{G} удалено.","set_name":P+f"Приват {B}%id%{G} теперь называется {B}%name%{G}.","taken":err(f"Название {B}%name%{E} уже занято.")}
m["setparent"]={"help":h("/ps setparent <приват | none>","родительский приват"),"help_desc":"Приват наследует владельцев, участников и флаги другого привата.",
"success":P+f"Родитель привата {B}%id%{G}: {B}%parent%","success_remove":P+f"Родитель привата {B}%id%{G} убран.",
"circular_inheritance":err("Получается замкнутое наследование, родитель не назначен.")}
m["merge"]={"help":h("/ps merge","объединить приваты"),"help_desc":"Объединяет приват, в котором вы стоите, с пересекающимися своими приватами.",
"disabled":err("Объединение приватов отключено."),"merged":P+f"{OK}Приваты объединены!","header":head("ОБЪЕДИНЕНИЕ %region%")+f"\n{G}Нажмите на приват, чтобы объединить",
"warning":G+"Внимание: настройки текущего привата будут удалены!","not_allowed":err("Этот тип привата нельзя объединять."),
"into":P+"Этот приват можно объединить с соседними.","no_region":P+"Рядом нет приватов для объединения.","click_to_merge":B+"Нажмите, чтобы объединить с %region%",
"auto_merged":P+f"Приват автоматически объединён с {B}%region%{G}."}
m["name"]["help_desc"]="Даёт привату название, чтобы его было легче найти."
open('/tmp/ps/messages.yml','w').write(yaml.dump(m,allow_unicode=True,width=4096,sort_keys=False,default_style="'"))
print(len(open('/tmp/ps/messages.yml').read()))
