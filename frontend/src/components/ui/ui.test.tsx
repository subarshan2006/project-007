import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import {
  Button,
  ConfirmDialog,
  DataTable,
  Drawer,
  EmptyState,
  FilterBar,
  Input,
  Modal,
  Pagination,
  SearchableSelect,
  Select,
  StatusBadge,
  ToastProvider,
  useToast,
} from './index';

function ToastTrigger() {
  const { pushToast } = useToast();
  return (
    <Button onClick={() => pushToast({ tone: 'success', title: 'Saved cleanly' })}>
      Trigger Toast
    </Button>
  );
}

describe('Reusable UI Component Kit (Sprint U1)', () => {
  it('renders Button, Input validation error, Select, and StatusBadge', () => {
    const onClick = vi.fn();
    render(
      <div>
        <Button onClick={onClick}>Save Student</Button>
        <Input label="Student Name" required error="Name is required" />
        <Select
          label="Language"
          options={[
            { value: 'ta', label: 'Tamil' },
            { value: 'en', label: 'English' },
          ]}
        />
        <StatusBadge tone="present">ACTIVE</StatusBadge>
      </div>
    );

    fireEvent.click(screen.getByRole('button', { name: 'Save Student' }));
    expect(onClick).toHaveBeenCalledTimes(1);
    expect(screen.getByRole('alert')).toHaveTextContent('Name is required');
    expect(screen.getByLabelText('Language')).toBeInTheDocument();
    expect(screen.getByText('ACTIVE')).toBeInTheDocument();
  });

  it('filters and selects options in SearchableSelect', () => {
    const onChange = vi.fn();
    render(
      <SearchableSelect
        label="Student"
        value=""
        onChange={onChange}
        options={[
          { value: 's1', label: 'Subarshan', subtitle: 'Grade 10' },
          { value: 's2', label: 'Superson', subtitle: 'Grade 12' },
        ]}
      />
    );

    fireEvent.click(screen.getByRole('button', { name: /Student/i }));
    fireEvent.change(screen.getByPlaceholderText('Type to search…'), {
      target: { value: 'Sup' },
    });
    expect(screen.queryByText('Subarshan')).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('option', { name: /Superson/i }));
    expect(onChange).toHaveBeenCalledWith('s2');
  });

  it('renders DataTable rows and EmptyState fallback', () => {
    const { rerender } = render(
      <DataTable
        data={[{ id: '1', name: 'Arjun', grade: 'Grade 10' }]}
        rowKey={(r) => r.id}
        columns={[
          { key: 'name', header: 'Name', render: (r) => r.name },
          { key: 'grade', header: 'Standard', render: (r) => r.grade },
        ]}
      />
    );

    expect(screen.getAllByText('Arjun').length).toBeGreaterThan(0);

    rerender(
      <DataTable
        data={[]}
        rowKey={(r: { id: string }) => r.id}
        columns={[]}
        emptyTitle="No students yet"
      />
    );
    expect(screen.getByText('No students yet')).toBeInTheDocument();
  });

  it('handles Modal, Drawer, ConfirmDialog, FilterBar, Pagination, EmptyState, and Toast', () => {
    const onConfirm = vi.fn();
    const onClose = vi.fn();
    const onPageChange = vi.fn();
    render(
      <ToastProvider>
        <ToastTrigger />
        <Modal open title="Edit Batch" onClose={onClose}>
          Modal Body
        </Modal>
        <Drawer open title="Student Quick View" onClose={onClose}>
          Drawer Body
        </Drawer>
        <ConfirmDialog
          open
          title="Archive Student"
          message="Are you sure?"
          tone="danger"
          onClose={onClose}
          onConfirm={onConfirm}
        />
        <FilterBar searchValue="" onSearchChange={vi.fn()} hasActiveFilters onClear={vi.fn()} />
        <Pagination page={0} totalPages={3} hasNext hasPrevious={false} onPageChange={onPageChange} />
        <EmptyState title="Nothing here" />
      </ToastProvider>
    );

    expect(screen.getByText('Modal Body')).toBeInTheDocument();
    expect(screen.getByText('Drawer Body')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Confirm' }));
    expect(onConfirm).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole('button', { name: /Next/i }));
    expect(onPageChange).toHaveBeenCalledWith(1);
    fireEvent.click(screen.getByRole('button', { name: 'Trigger Toast' }));
    expect(screen.getByText('Saved cleanly')).toBeInTheDocument();
  });
});
