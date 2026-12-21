import com.alibaba.qlexpress4.test.constructor.ListResult;

values = new ArrayList();
values.add(1);
values.add(2);
result = new ListResult(values);
assert(result.contents.size() == 2);
assert(result.contents[0] == 1);
