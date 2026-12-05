import { Space } from 'antd';
import DataTablePage from '../components/DataTablePage';
import { fieldLabel } from '../i18n/fields';

export default function EventsPage() {
  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <DataTablePage
        title="领域事件（发件箱）"
        description="发布即落库、按订阅者幂等消费、失败重试 3 次进死信队列；支持手动投递待处理事件。"
        endpoint="/events"
        rowKey="event_id"
        actions={[{ label: '手动投递待处理事件', endpoint: '/events/dispatch' }]}
        columns={[
          { title: fieldLabel('event_id'), dataIndex: 'event_id', width: 170 },
          { title: fieldLabel('event_type'), dataIndex: 'event_type', width: 260 },
          { title: fieldLabel('status'), dataIndex: 'status', width: 120 },
          { title: fieldLabel('occurred_at'), dataIndex: 'occurred_at', width: 200 },
          { title: fieldLabel('payload'), dataIndex: 'payload', width: 360, render: (v: any) => JSON.stringify(v) }
        ]}
      />
      <DataTablePage
        title="死信队列"
        endpoint="/events/dead-letters"
        rowKey="dead_id"
        columns={[
          { title: fieldLabel('dead_id'), dataIndex: 'dead_id', width: 100 },
          { title: fieldLabel('event_id'), dataIndex: 'event_id', width: 170 },
          { title: fieldLabel('consumer'), dataIndex: 'consumer', width: 180 },
          { title: fieldLabel('event_type'), dataIndex: 'event_type', width: 220 },
          { title: fieldLabel('reason'), dataIndex: 'reason', width: 240 },
          { title: fieldLabel('at'), dataIndex: 'at', width: 200 }
        ]}
      />
      <DataTablePage
        title="事务补偿（Saga）"
        endpoint="/sagas"
        rowKey="saga_id"
        columns={[
          { title: fieldLabel('saga_id'), dataIndex: 'saga_id', width: 180 },
          { title: fieldLabel('kind'), dataIndex: 'kind', width: 120 },
          { title: fieldLabel('status'), dataIndex: 'status', width: 130 },
          { title: fieldLabel('steps'), dataIndex: 'steps', width: 360, render: (v: any) => JSON.stringify(v) },
          { title: fieldLabel('created_at'), dataIndex: 'created_at', width: 200 }
        ]}
      />
    </Space>
  );
}
