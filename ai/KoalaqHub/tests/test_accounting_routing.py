import importlib.util
import datetime
from pathlib import Path


# Loading this pure semantics module directly keeps the test independent from
# the application's external service setup.
_MODULE_PATH = Path(__file__).parents[1] / "koalaq_hub" / "accounting_semantics.py"
_SPEC = importlib.util.spec_from_file_location("accounting_routing", _MODULE_PATH)
_MODULE = importlib.util.module_from_spec(_SPEC)
assert _SPEC.loader is not None
_SPEC.loader.exec_module(_MODULE)
single_accounting_arguments_for_request = _MODULE.single_accounting_arguments_for_request
allows_multiple_accounting_entries = _MODULE.allows_multiple_accounting_entries
accounting_date_for_request = _MODULE.accounting_date_for_request
accounting_time_for_request = _MODULE.accounting_time_for_request
select_accounting_type = _MODULE.select_accounting_type


def test_short_breakfast_request_becomes_one_canonical_entry():
    assert single_accounting_arguments_for_request("今天早餐花费1.5") == {
        "title": "早餐支出",
        "money": "1.5",
        "note": "早餐支出",
    }


def test_terse_scene_and_amount_is_also_a_single_entry():
    assert single_accounting_arguments_for_request("早餐1.5元") == {
        "title": "早餐支出",
        "money": "1.5",
        "note": "早餐支出",
    }


def test_income_request_is_not_misclassified_as_expense():
    assert single_accounting_arguments_for_request("今天工资到账8000元") == {
        "title": "工资收入",
        "money": "8000",
        "note": "工资收入",
    }


def test_query_update_transfer_and_multi_entry_requests_are_not_auto_written():
    assert single_accounting_arguments_for_request("今天早餐花了多少") is None
    assert single_accounting_arguments_for_request("把早餐1.5改成2元") is None
    assert single_accounting_arguments_for_request("从微信转账100元到银行卡") is None
    assert single_accounting_arguments_for_request("分别记录早餐5元和午餐12元") is None
    assert single_accounting_arguments_for_request("记录两笔支出，一笔5元一笔12元") is None


def test_date_is_not_treated_as_the_amount():
    result = single_accounting_arguments_for_request("2026-10-13早餐花了8元")
    assert result is not None
    assert result["money"] == "8"


def test_multiple_amounts_explicitly_allow_multiple_entries():
    assert allows_multiple_accounting_entries("早餐5元，午餐12元") is True
    assert single_accounting_arguments_for_request("早餐5元，午餐12元") is None


def test_yesterday_evening_side_income_is_normalized_deterministically():
    assert single_accounting_arguments_for_request("昨天晚上赚外快30元") == {
        "title": "外快收入",
        "money": "30",
        "note": "外快收入",
    }
    assert accounting_date_for_request(
        "昨天晚上赚外快30元", datetime.date(2026, 10, 13)
    ) == "2026-10-12"
    assert accounting_time_for_request(
        "昨天晚上赚外快30元", datetime.datetime(2026, 10, 13, 10, 32)
    ) == "20:00:00"


def test_decimal_amount_is_never_treated_as_a_future_month_and_day():
    today = datetime.date(2026, 10, 13)

    assert accounting_date_for_request("今天午饭11.5", today) == "2026-10-13"
    assert accounting_date_for_request("午饭11.5", today) == "2026-10-13"
    assert accounting_date_for_request("昨天午饭11.5", today) == "2026-10-12"


def test_unambiguous_short_dates_are_still_supported():
    today = datetime.date(2026, 10, 13)

    assert accounting_date_for_request("11/5午饭20元", today) == "2026-11-05"
    assert accounting_date_for_request("11-5午饭20元", today) == "2026-11-05"
    assert accounting_date_for_request("11.5号午饭20元", today) == "2026-11-05"


def test_income_category_never_falls_back_to_food():
    types = [
        {"id": 1, "tname": "饮食", "action": {"id": 16, "handle": 1}},
        {"id": 2, "tname": "兼职收入", "action": {"id": 15, "handle": 0}},
        {"id": 3, "tname": "其他收入", "action": {"id": 15, "handle": 0}},
    ]
    selected = select_accounting_type("昨天晚上赚外快30元", types, wanted_handle=0)
    assert selected is not None
    assert selected["id"] == 2

# 分类树必须包含真实子类，才能覆盖“首项早餐”这一回归。
def _meal_types():
    return [{
        "id": 100, "tname": "餐饮", "action": {"id": 16, "handle": 1},
        "childrenTypes": [
            {"id": 101, "tname": "早餐"},
            {"id": 102, "tname": "午餐"},
            {"id": 103, "tname": "晚餐"},
            {"id": 104, "tname": "饮品"},
        ],
    }]


def test_meal_subcategories_follow_meaning_not_tree_order():
    for text, expected in [("早餐8元",101),("早饭8元",101),("午餐14.5元",102),("午饭14.5元",102),("中饭14.5元",102),("晚餐25元",103),("晚饭25元",103),("买午饭14.5元",102),("买奶茶12元",104)]:
        for reverse in (False, True):
            types = _meal_types()
            if reverse:
                types[0]["childrenTypes"].reverse()
            selected = select_accounting_type(text, types, 1)
            assert selected["id"] == expected, text
            assert selected["action"]["handle"] == 1


def test_missing_specific_meal_falls_back_to_parent_never_breakfast():
    types = _meal_types()
    types[0]["childrenTypes"] = types[0]["childrenTypes"][:1]
    assert select_accounting_type("午餐14.5元", types, 1)["id"] == 100
    assert select_accounting_type("晚饭25元", types, 1)["id"] == 100
    assert select_accounting_type("吃饭25元", types, 1)["id"] == 100


def test_unavailable_or_wrong_direction_subtypes_are_never_selected():
    types = _meal_types()
    types[0]["childrenTypes"][1]["disable"] = True
    types.append({"id": 200, "tname": "午餐", "action": {"id": 15, "handle": 0}})
    assert select_accounting_type("午餐14.5元", types, 1)["id"] == 100


def test_custom_subcategory_is_preferred_over_parent():
    types = _meal_types()
    types[0]["childrenTypes"].append({"id": 105, "tname": "工作午餐"})
    assert select_accounting_type("工作午餐25元", types, 1)["id"] == 105

import random
import re
import pytest


def default_category_tree():
    """Use the shipped category schema as the fixture, including all real siblings."""
    sql = (Path(__file__).parents[3] / 'Server/YD_JZ/src/main/resources/db/changelog/category-defaults.sql').read_text(encoding='utf-8')
    roots = {}
    index = 300
    for line in sql.splitlines():
        root = re.search(r"SELECT '([^']+)',-1,", line)
        child = re.search(r"SELECT '([^']+)',p.id,.*p.t_name='([^']+)'", line)
        handle = re.search(r'WHERE handle=(\d)', line)
        if not handle:
            continue
        handle = int(handle.group(1))
        index += 1
        action = {'id':15 if handle == 0 else 16 if handle == 1 else 17, 'handle':handle}
        if root:
            roots[(handle,root.group(1))] = {'id':index,'tname':root.group(1),'action':action,'childrenTypes':[]}
        elif child:
            roots[(handle,child.group(2))]['childrenTypes'].append({'id':index,'tname':child.group(1),'action':action})
    return list(roots.values())


CATEGORY_EXAMPLES = [
    ('早餐8元',1,'餐饮','早餐'),('午饭14.5元',1,'餐饮','午餐'),('晚饭25元',1,'餐饮','晚餐'),
    ('买奶茶12元',1,'餐饮','饮品'),('买薯片7元',1,'餐饮','零食'),('买香蕉9元',1,'餐饮','水果'),
    ('买外套200元',1,'购物','服饰鞋包'),('买纸巾8元',1,'购物','生活用品'),
    ('买耳机200元',1,'购物','数码家电'),('买口红100元',1,'购物','美妆护肤'),
    ('坐地铁3元',1,'交通','公交地铁'),('滴滴28元',1,'交通','打车'),
    ('加油300元',1,'交通','加油'),('停车10元',1,'交通','停车'),('高铁票200元',1,'交通','火车机票'),
    ('交房租2000元',1,'住房','房租'),('电费80元',1,'住房','水电燃气'),
    ('交物业费100元',1,'住房','物业'),('手机充值50元',1,'住房','网络通讯'),
    ('买电影票30元',1,'休闲娱乐','电影'),('游戏充值60元',1,'休闲娱乐','游戏'),
    ('健身100元',1,'休闲娱乐','运动'),('旅游门票60元',1,'休闲娱乐','旅行'),
    ('医院挂号20元',1,'医疗健康','看病'),('药店买感冒药25元',1,'医疗健康','药品'),
    ('体检300元',1,'医疗健康','体检'),('买教材50元',1,'学习办公','书籍'),
    ('报名网课100元',1,'学习办公','课程'),('买本子5元',1,'学习办公','文具'),
    ('ChatGPT订阅140元',1,'学习办公','软件订阅'),
    ('买猫粮80元',1,'宠物','宠物食品'),('买猫砂30元',1,'宠物','宠物用品'),
    ('宠物医院看病200元',1,'宠物','宠物医疗'),
    ('买奶粉150元',1,'母婴','奶粉辅食'),('买玩具30元',1,'母婴','童装玩具'),
    ('给宝宝买衣服80元',1,'母婴','童装玩具'),
    ('朋友结婚随礼500元',1,'资金往来','人情礼金'),('请客100元',1,'资金往来','请客送礼'),
    ('工资到账8000元',0,'职业收入','工资'),('绩效奖金收入2000元',0,'职业收入','奖金'),
    ('兼职收入100元',0,'职业收入','兼职'),('销售到账500元',0,'经营收入','销售收入'),
    ('服务费到账300元',0,'经营收入','服务收入'),
    ('利息到账3元',0,'保险理财','利息'),('基金收益到账50元',0,'保险理财','投资收益'),
    ('保险理赔款到账1000元',0,'保险理财','保险赔付'),
    ('收到红包20元',0,'资金往来','收红包'),('收到礼金500元',0,'资金往来','收礼金'),
    ('彩票中奖收入20元',0,'好运收入','中奖'),
]


@pytest.mark.parametrize('text,handle,parent,child', CATEGORY_EXAMPLES)
def test_every_default_subcategory_matches_user_purpose_independent_of_order(text, handle, parent, child):
    for seed in range(5):
        types = default_category_tree()
        rng = random.Random(seed)
        rng.shuffle(types)
        for root in types:
            rng.shuffle(root['childrenTypes'])
        selected = select_accounting_type(text, types, handle)
        expected = next(c for p in types if p['tname'] == parent and p['action']['handle'] == handle for c in p['childrenTypes'] if c['tname'] == child)
        assert selected is not None
        assert selected['id'] == expected['id'], (text, seed, selected)


@pytest.mark.parametrize('text,parent', [('购物100元','购物'),('交通20元','交通'),('住房100元','住房'),('学习办公50元','学习办公'),('宠物20元','宠物')])
def test_generic_purpose_uses_parent_not_first_child(text, parent):
    selected = select_accounting_type(text, default_category_tree(), 1)
    assert selected['tname'] == parent


def test_unclear_purpose_uses_other_or_requires_clarification_without_other():
    assert select_accounting_type('记一笔支出10元', default_category_tree(), 1)['tname'] == '其他支出'
    assert select_accounting_type('收入10元', default_category_tree(), 0)['tname'] == '其他收入'
    assert select_accounting_type('花了10元', _meal_types(), 1) is None


def test_missing_or_disabled_subtype_uses_its_parent_instead_of_a_sibling():
    for family, child in [('购物','美妆护肤'),('交通','打车'),('住房','网络通讯'),('宠物','宠物医疗')]:
        example = next(row for row in CATEGORY_EXAMPLES if row[2:]==(family,child))
        types = default_category_tree()
        parent = next(p for p in types if p['tname']==family)
        next(c for c in parent['childrenTypes'] if c['tname']==child)['disable'] = True
        assert select_accounting_type(example[0], types, example[1])['id'] == parent['id']


def test_ambiguous_custom_subtypes_do_not_win_by_longer_name_or_order():
    types = _meal_types()
    types[0]['childrenTypes'].append({'id':105,'tname':'工作午餐'})
    assert select_accounting_type('午餐25元', types, 1)['id'] == 102
    # Neither of two equal custom subtypes is justified without context.
    types[0]['childrenTypes'] = [{'id':106,'tname':'咖啡'},{'id':107,'tname':'奶茶'}]
    assert select_accounting_type('咖啡和奶茶25元', types, 1)['id'] == 100

@pytest.mark.parametrize('text,handle', [('银行利息3元',0),('基金收益50元',0),('彩票中奖20元',0),('支付贷款利息30元',1),('工资到账8000元',0),('支付工资8000元',1)])
def test_direction_follows_income_or_expense_meaning_before_selecting_subtype(text,handle):
    assert _MODULE.accounting_handle_for_request(text) == handle


def test_all_examples_have_the_expected_direction():
    for text,handle,_,_ in CATEGORY_EXAMPLES:
        assert _MODULE.accounting_handle_for_request(text) == handle, text


def test_advance_meals_across_year_boundary():
    today = datetime.date(2026, 12, 31)
    for text, expected in [
        ("预订明天午饭11.5", "2027-01-01"),
        ("今天预定后天餐食20元", "2027-01-02"),
        ("大后天晚餐30元", "2027-01-03"),
        ("今天预订下周一的午餐20元", "2027-01-04"),
        ("下个月5号早餐10.5", "2027-01-05"),
        ("明年1月6日午餐20元", "2027-01-06"),
        ("12月31号午餐20元", "2026-12-31"),
    ]:
        assert accounting_date_for_request(text, today) == expected
        assert single_accounting_arguments_for_request(text) is not None
